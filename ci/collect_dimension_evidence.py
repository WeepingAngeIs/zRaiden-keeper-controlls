"""Consolidate one headless natural-dimension boundary with unchanged prior originals."""
import argparse
import json
import os
from pathlib import Path
from collect_live_evidence import copy, digest, read, require, safe_files
from collect_evidence import evidence_kind
from collect_adventure_evidence import MODS
from collect_adventure_continuation import HASHES

ROOT = Path(__file__).resolve().parents[1]
DIMENSION = 'raidkeeper_tests:noise_probe'
CHECKS = {'packaged_production_runtime','world_fixture_bootstrap','dimension_boundary_positive_control'} | {
    f'{prefix}_{DIMENSION}_{mode}' for prefix in ('terrain_admission','fresh_chunks') for mode in ('enabled','excluded')
} | {'native_dimension_gate_enabled','native_dimension_gate_excluded'}


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    for name in ('prior','new','output'): parser.add_argument('--'+name,type=Path,required=True)
    args = parser.parse_args()
    require(os.environ.get('GITHUB_ACTIONS') == 'true', 'Hosted-only evidence consolidation')
    current = {'repository':os.environ['GITHUB_REPOSITORY'],'run_id':os.environ['GITHUB_RUN_ID'],'commit':os.environ['GITHUB_SHA']}
    current['run_url'] = f"https://github.com/{current['repository']}/actions/runs/{current['run_id']}"
    reuse = read(ROOT/'build/dimension-prior-reuse.json')
    require(reuse.get('verified') is True and reuse.get('original_files_unchanged') is True and reuse.get('current_run') == current, 'Wrong reuse verification')
    prior,new,output = args.prior.resolve(),args.new.resolve(),args.output.resolve()
    require(all(s != output and s not in output.parents and output not in s.parents for s in (prior,new)), 'Output must be separate')
    require(not output.exists() or not any(output.iterdir()), 'Output must start empty'); output.mkdir(parents=True,exist_ok=True)
    files,warnings = [],[]
    expected = {f['path']:f for f in reuse['validated_files']}
    for path,relative in safe_files(prior):
        pin = expected.get(relative.as_posix(),{})
        require(digest(path) == pin.get('sha256') and path.stat().st_size == pin.get('bytes'), 'Prior original changed after verification')
        files.append(copy(path,relative,'prior-green',output,'unchanged-original-evidence'))
    require(len(files) == len(expected) == 449, 'Prior canonical batch incomplete')
    files.append(copy(ROOT/'build/dimension-prior-reuse.json',Path('dimension-prior-reuse.json'),'provenance',output,'reuse-validation'))
    for path,relative in safe_files(new):
        category = evidence_kind(relative)
        if relative.as_posix() in {'fixture-source.json','packaged-runtime-target.json'}: category = 'result'
        if category:
            require(path.suffix.lower() != '.png', 'This headless case must not invent new screenshot provenance')
            files.append(copy(path,relative,'dimension-boundary',output,category))
    report_path = output/'dimension-boundary/raidkeeper-gametest-results.json'
    report = read(report_path) if report_path.is_file() else {}
    if not (report.get('status') == 'passed' and report.get('phase') == 'dimension-boundary' and all(report.get(k) == v for k,v in current.items())):
        warnings.append('Headless boundary failed, incomplete or wrong run: '+str(report.get('error','no final report')))
    checks = {c.get('check') for c in report.get('checks',[]) if c.get('status') == 'passed'}
    if checks != CHECKS or len(report.get('checks',[])) != len(CHECKS): warnings.append('Exact nine scoped checks not established; old matrices must not run')
    identity = report.get('runtime_identity') or {}; mods = identity.get('loaded_mods') or {}; jar = identity.get('packaged_jar') or {}
    runtime_valid = identity.get('verified') is True and identity.get('java',{}).get('matches_deployed_runtime') is True
    runtime_valid = runtime_valid and all(mods.get(k,{}).get('version') == v for k,v in MODS.items()) and all(mods.get(k,{}).get('sha256') == v for k,v in HASHES.items())
    runtime_valid = runtime_valid and mods.get('raidkeeper',{}).get('version') == '0.1.0-beta.3' and all(jar.get(k) == v for k,v in reuse['jar'].items())
    runtime_valid = runtime_valid and all(jar.get(k) is True for k in ('origin_matches_expected','resources_verified','tests_excluded'))
    if not runtime_valid: warnings.append('Exact packaged beta.3/native dependency/runtime identity not established')
    boundary = report.get('dimension_boundary') or {}; modes = boundary.get('modes',[])
    if not (boundary.get('completed') is True and boundary.get('dimension') == DIMENSION
            and boundary.get('global_generation_enabled_in_both_modes') is True and boundary.get('direct_feature_invocations') == 0
            and boundary.get('rendered_client') is False and boundary.get('existing_positive_controls_retained',0) > 0
            and len(boundary.get('positive_controls',[])) == boundary.get('existing_positive_controls_retained')
            and [m.get('mode') for m in modes] == ['enabled','excluded']): warnings.append('Single synthetic boundary and retained natural control not established')
    for mode in modes:
        name = mode.get('mode'); allowed = name == 'enabled'; attempts = mode.get('attempts',[]); count = len(attempts)
        valid = count > 0 and count == mode.get('entries') == mode.get('returns') == mode.get('eligible_before_dimension_gate') and mode.get('in_flight') == 0
        valid = valid and mode.get('dimension') == DIMENSION and mode.get('global_generation_enabled') is True and mode.get('dimension_rate') == (1 if allowed else 0)
        valid = valid and mode.get('random_gate_entries') == (count if allowed else 0)
        valid = valid and all(a.get('dimension') == DIMENSION and a.get('dimension_rate') == (1 if allowed else 0)
                and all(a.get(k) is True for k in ('native_biome_decoration_context','global_generation_enabled','native_tier_available','native_type_available','native_return_observed'))
                and a.get('random_rate_gate_reached') is allowed for a in attempts)
        if allowed:
            valid = valid and 1 <= mode.get('requested_full_chunks',0) <= 64 and mode.get('native_successes',0) > 0 and mode.get('observed_crystal_block_entities',0) > 0
            valid = valid and any(a.get('native_placed') is True for a in attempts)
        else:
            valid = valid and mode.get('requested_full_chunks') == 16 and mode.get('native_successes') == mode.get('observed_crystal_block_entities') == 0
            valid = valid and mode.get('existing_positive_controls_retained') is True and all(a.get('native_placed') is False for a in attempts)
        if not valid: warnings.append(str(name)+': natural placement / deterministic pre-RNG denial evidence incomplete')
    source_path = output/'dimension-boundary/fixture-source.json'; source = read(source_path) if source_path.is_file() else {}
    if not (source.get('preset_imported') is False and source.get('scope') == 'synthetic-dimension-boundary' and source.get('rendered_client') is False):
        warnings.append('Explicit synthetic input provenance missing')
    conclusion = os.environ.get('KEEPER_DIMENSION_JOB_CONCLUSION','unknown')
    if conclusion != 'success': warnings.append('Scoped generation job conclusion: '+conclusion)
    limits = ['New evidence is headless: logs/results only, no new screenshot or separate visual demo. Previously rendered originals retain their actual run and scope.',
              'The tested dimension is only raidkeeper_tests:noise_probe with vanilla Overworld noise/biomes. This does not establish actual Overworld, End, Aether or Eternal Starlight generation on beta.3.',
              'Synthetic per-dimension rate 1 versus 0 with global generation enabled. No private/archived preset is imported or inferred; no natural-rate distribution or pack-balance claim.',
              'No second generator or direct feature-placement call. Native FULL chunk requests drive biome decoration; passive observers do not consume RNG, modify terrain or override native results.',
              'Earlier beta.2 headless checks remain beta.2 evidence. Compact-tooltip and reconnect beta.3 results are preserved byte-for-byte and not replayed. Carry On is only an existing exact dependency here; no interaction/parity claim.',
              'Worlds, config dumps, player storage, credentials and upstream mod archives/assets are excluded from the evidence artifact.']
    index = {'schema_version':16,'artifact':'Raid-Den-Keeper-Controls-test-evidence','current_run':current,'jar':reuse['jar'],'original_build':reuse['original_build'],
             'prior_green':reuse['source'],'prior_files_unchanged':449,'dimension_boundary_complete':not warnings,'reconnect_complete_reused':True,
             'compact_visual_complete_reused':True,'ui_complete_reused':True,'runtime_validated':bool(runtime_valid),'runtime_identity':identity,
             'dimension_boundary':boundary,'new_screenshots':[],'files':files,'warnings':warnings,'limitations':limits}
    (output/'index.json').write_text(json.dumps(index,indent=2)+'\n')
    lines = ['# Raid Keeper beta.3 natural dimension-policy evidence','',f"Hosted run: {current['run_url']}",f"Verification commit: `{current['commit']}`. Complete: **{not warnings}**.",'',
             f"Exact unchanged JAR: `{reuse['jar']['filename']}` — {reuse['jar']['bytes']:,} bytes; SHA-256 `{reuse['jar']['sha256']}`.",'',
             '## One natural allow/deny boundary','','| Mode | Rate | FULL chunks | Native calls | Random gate reached | Native successes | Observed crystal entities |','| --- | ---: | ---: | ---: | ---: | ---: | ---: |']
    for m in modes: lines.append('| '+' | '.join(str(m.get(k,'missing')) for k in ('mode','dimension_rate','requested_full_chunks','entries','random_gate_entries','native_successes','observed_crystal_block_entities'))+' |')
    lines += ['','The positive control must place a real native den. Rate-zero attempts must meet pre-dimension prerequisites and return false before the upstream random-rate check. Existing positive-control block entities must survive the policy edit.','',
              '## Original evidence','','[Raw headless results](dimension-boundary/raidkeeper-gametest-results.json). This new headless check has **no screenshot**.',
              '[Prior canonical evidence and original captures](prior-green/EVIDENCE.md) retains all 449 original files, including the completed compact and reconnect cases.','']+['- '+s for s in limits]
    if warnings: lines += ['','## Unresolved findings','']+['- '+s for s in warnings]
    lines += ['','SHA256SUMS covers every bundled file except itself.','']
    (output/'EVIDENCE.md').write_text('\n'.join(lines))
    (output/'SHA256SUMS').write_text('\n'.join(sorted(f'{digest(path)}  {relative.as_posix()}' for path,relative in safe_files(output)))+'\n')
    print(json.dumps({'dimension_boundary_complete':not warnings,'prior_files_unchanged':449,'new_screenshots':0,'warnings':warnings},indent=2))
    if conclusion == 'success': require(not warnings,'Runtime passed but scoped evidence validation is incomplete')


if __name__ == '__main__': main()
