"""Preserve original prior bytes and consolidate only the one supported occupied-den update."""
import argparse
import json
import os
from pathlib import Path
from collect_live_evidence import BLOCKED, copy, digest, read, require, safe_files
from collect_adventure_evidence import MODS, kind
from collect_adventure_continuation import HASHES

ROOT = Path(__file__).resolve().parents[1]
CAPTURES = {'occupied-update-01-before.png', 'occupied-update-02-updated.png', 'occupied-update-03-usable.png'}
CHECKS = {'client': {'one_native_occupied_update', 'updated_den_native_usability', 'independent_server_completion'},
          'server': {'exact_runtime', 'real_no_addon_connection', 'one_native_occupied_update', 'updated_den_native_usability'}}
COMMAND = 'crd dens 8 200 8 boss cobblemonraiddens:aerodactyl NONE false'


def main():
    p = argparse.ArgumentParser(description=__doc__)
    for name in ('prior','new','output'): p.add_argument('--'+name,type=Path,required=True)
    a = p.parse_args()
    require(os.environ.get('GITHUB_ACTIONS') == 'true', 'Hosted-only consolidation')
    current = {'repository':os.environ['GITHUB_REPOSITORY'],'run_id':os.environ['GITHUB_RUN_ID'],'commit':os.environ['GITHUB_SHA']}
    current['run_url'] = f"https://github.com/{current['repository']}/actions/runs/{current['run_id']}"
    reuse = read(ROOT/'build/occupied-update-prior-reuse.json')
    require(reuse.get('verified') is True and reuse.get('original_files_unchanged') is True and reuse.get('current_run') == current, 'Prior reuse not verified for this run')
    prior,new,output = a.prior.resolve(),a.new.resolve(),a.output.resolve()
    require(all(s != output and s not in output.parents and output not in s.parents for s in (prior,new)), 'Output must be separate')
    require(not output.exists() or not any(output.iterdir()), 'Output must start empty'); output.mkdir(parents=True,exist_ok=True)
    files,warnings = [],[]
    expected = {f['path']:f for f in reuse['validated_files']}
    for path,relative in safe_files(prior):
        pin = expected.get(relative.as_posix(),{})
        require(digest(path) == pin.get('sha256') and path.stat().st_size == pin.get('bytes'), 'Prior bytes changed after validation')
        files.append(copy(path,relative,'prior-green',output,'unchanged-original-evidence'))
    require(len(files) == len(expected) == 487, 'Prior batch incomplete')
    files.append(copy(ROOT/'build/occupied-update-prior-reuse.json',Path('occupied-update-prior-reuse.json'),'provenance',output,'reuse-validation'))
    for path,relative in safe_files(new):
        if any(s.startswith('.') or s.lower() in BLOCKED for s in relative.parts): continue
        category = kind(relative)
        if relative.parts[:2] == ('candidate','screenshots') and relative.name in CAPTURES: category = 'original-in-game-screenshot'
        if relative.name in {'client-occupied-update-inputs.json','server-occupied-update.json','client-flow-progress.json'}: category = 'result'
        if category: files.append(copy(path,relative,'occupied-update-client',output,category))
    def report(name,required=True):
        path = output/'occupied-update-client/candidate'/name
        if path.is_file(): return read(path)
        if required: warnings.append('Missing '+name+'; no pass inferred')
        return {}
    client,server,launch,progress = report('client-results.json'),report('server-results.json'),report('launch-result.json'),report('client-progress.json',False)
    identities = {}
    for side,value in (('client',client),('server',server)):
        if not (value.get('passed') is True and value.get('scenario') == 'operator_occupied_update' and all(value.get(k) == v for k,v in current.items())):
            warnings.append(f"{side}: missing, failed or wrong execution provenance: {value.get('error','no final result')}")
        identity = value.get('runtime_identity') or {}; mods = identity.get('loaded_mods') or {}
        valid = identity.get('verified') is True and identity.get('java',{}).get('matches_deployed_runtime') is True
        valid = valid and all(mods.get(k,{}).get('version') == v for k,v in MODS.items()) and all(mods.get(k,{}).get('sha256') == v for k,v in HASHES.items())
        if side == 'server':
            jar = identity.get('packaged_jar',{})
            valid = valid and all(jar.get(k) == v for k,v in reuse['jar'].items()) and all(jar.get(k) is True for k in ('origin_matches_expected','resources_verified','tests_excluded'))
            valid = valid and mods.get('raidkeeper',{}).get('version') == '0.1.0-beta.3'
            if value.get('manual_parity') != {}: warnings.append('Completed manual checks were unexpectedly executed')
        else:
            valid = valid and identity.get('keeper_absent') is True and 'raidkeeper' not in mods and len(identity.get('absent_resources',{})) == 5 and all(identity.get('absent_resources',{}).values())
            if value.get('native_chat_commands') != ['crd dens 8 200 8 boss cobblemonraiddens:aerodactyl NONE false'] or value.get('fixture_setup_commands') != 3:
                warnings.append('Unexpected command sequence; only initial setup and final certification are allowed')
        identities[side] = {'validated':bool(valid),'runtime_identity':identity}
        if not valid: warnings.append(side+': exact runtime/product presence not validated')
        actual = {c.get('check') for c in value.get('checks',[]) if c.get('status') == 'passed'}
        if actual != CHECKS[side]: warnings.append(side+': missing required checks '+str(sorted(CHECKS[side]-actual)))
    if not (launch.get('passed') is True and launch.get('client_exit_code') == launch.get('server_exit_code') == 0
            and launch.get('product_sha256') == reuse['jar']['sha256'] and launch.get('scenario') == 'operator_occupied_update'
            and launch.get('run_id') == current['run_id'] and launch.get('commit') == current['commit']): warnings.append('Hosted launcher did not establish clean completion of this exact case')
    screenshots,seen = [],set()
    for capture in (client if client.get('scenarios') else progress).get('scenarios',[]):
        name = capture.get('screenshot'); relative = f'occupied-update-client/candidate/screenshots/{name}'
        matches = [f for f in files if f['path'] == relative and f['kind'] == 'original-in-game-screenshot']
        valid = name in CAPTURES and name not in seen and len(matches) == 1 and all(matches[0][k] == capture.get(k) for k in ('bytes','sha256'))
        valid = valid and capture.get('client_connected') is True and capture.get('client_product_present') is False and capture.get('server_product_present') is True
        valid = valid and capture.get('server_product_sha256') == reuse['jar']['sha256'] and capture.get('scenario') == 'operator_occupied_update' and all(capture.get(k) == v for k,v in current.items())
        if valid: seen.add(name)
        else: warnings.append('Original capture/provenance not validated: '+str(name))
        screenshots.append({**capture,'path':relative if matches else None,'original_file_validated':bool(valid),'tested_server_jar':reuse['jar']})
    if seen != CAPTURES: warnings.append('Missing original captures: '+str(sorted(CAPTURES-seen)))
    raid = server.get('final_state',{}).get('raid',{})
    outcome = raid.get('occupied_update',{})
    expected = {'completed':True, 'update_verified':True, 'usable_native_battle':True,
                'native_command':COMMAND, 'native_operator_level':2, 'native_calls':1, 'native_returns':1, 'native_return':1,
                'target':'8,200,8', 'dimension':'minecraft:overworld', 'target_was_occupied_den':True, 'valid_floor':True,
                'scan_bounds':'x=0..16,y=199..205,z=0..16', 'scanned_blocks':2023, 'neighbor_blocks':2022,
                'before_den_blocks':1, 'before_den_block_entities':1, 'den_blocks':1, 'den_block_entities':1,
                'changed_positions':['8,200,8'], 'neighbors_unchanged':True, 'same_den_uuid':True, 'same_block_entity_object':True, 'native_existing_branch_calls':1, 'natural_generation_disabled':True}
    if not (all(outcome.get(k)==v for k,v in expected.items()) and outcome.get('stable_server_ticks',0)>=100
            and len(outcome.get('before_neighbors_sha256',''))==64 and outcome.get('before_neighbors_sha256')==outcome.get('after_neighbors_sha256')
            and outcome.get('before_volume_sha256')!=outcome.get('after_volume_sha256')
            and outcome.get('last_observed_tick',0)-outcome.get('first_update_tick',0)==outcome.get('stable_server_ticks')):
        warnings.append('Native occupied-update entry, exactly one den, unchanged neighbors or stable observations not established')
    before_settings=outcome.get('before_settings',{});after_settings=outcome.get('after_settings',{})
    expected_before={'boss':'cobblemonraiddens:magikarp','cycle_mode':'CONFIG','tier':'TIER_TWO','type':'WATER','adventure':False,'active':True,'can_reset':False,'clears':0}
    expected_after={'boss':'cobblemonraiddens:aerodactyl','cycle_mode':'NONE','tier':'TIER_FIVE','type':'ROCK','adventure':True,'active':True,'can_reset':False,'clears':0}
    if not (all(before_settings.get(k)==v for k,v in expected_before.items())
            and all(after_settings.get(k)==v for k,v in expected_after.items())
            and outcome.get('seed_uuid')==before_settings.get('uuid')==after_settings.get('uuid')==outcome.get('uuid')
            and outcome.get('seed_settings')==before_settings):
        warnings.append('Intended native boss/cycle/derived-setting changes or original occupied den identity not established')
    instances=raid.get('instances',[])
    if not (raid.get('prepared') is True and raid.get('player_is_operator') is False and raid.get('instance_count')==1
            and raid.get('key_count')==0 and raid.get('ball_count')==4 and raid.get('den_clears')==0
            and all(raid.get(k) is True for k in ('participant','native_host_observed','in_raid_dimension','battle_present','den_retained'))
            and raid.get('raid_id')==outcome.get('uuid') and raid.get('battle_id')==outcome.get('battle_id')
            and len(instances)==1 and instances[0].get('battle_started') is True and instances[0].get('send_out') is True):
        warnings.append('Same updated den did not establish one genuine ordinary-player battle')
    by_name={c.get('screenshot'):c for c in screenshots}
    before=by_name.get('occupied-update-01-before.png',{}).get('observed_server_state',{})
    created=by_name.get('occupied-update-02-updated.png',{}).get('observed_server_state',{})
    usable=by_name.get('occupied-update-03-usable.png',{})
    if not (before.get('den',{}).get('present') is True and before.get('den',{}).get('boss')=='cobblemonraiddens:magikarp'
            and before.get('den',{}).get('cycle_mode')=='CONFIG' and before.get('den',{}).get('uuid')==outcome.get('uuid') and before.get('player',{}).get('operator') is True
            and created.get('player',{}).get('operator') is True and created.get('den',{}).get('uuid')==outcome.get('uuid')
            and created.get('raid',{}).get('occupied_update',{}).get('update_verified') is True
            and usable.get('screen_class')=='com.cobblemon.mod.common.client.gui.battle.BattleGUI'
            and usable.get('observed_server_state',{}).get('raid',{}).get('battle_id')==outcome.get('battle_id')):
        warnings.append('Original before/created/usable captures do not match the independently observed sequence')
    conclusion=os.environ.get('KEEPER_OCCUPIED_UPDATE_JOB_CONCLUSION','unknown')
    if conclusion!='success': warnings.append('New occupied-update job conclusion: '+conclusion)
    limits=[
        'One native OP2 /crd dens occupied-den update at minecraft:overworld 8,200,8 on the exact beta.3 archive. The ordinary Magikarp/CONFIG den is an explicit fixture seed, not a repeated fresh-placement test. Native createRaidDenFromExisting must retain the block entity object/UUID and change boss, cycle, tier, type and adventure flag as intended. The passive observer compares block states and block-entity NBT in x=0..16,y=199..205,z=0..16 (2023 blocks); only the target changes. This is a bounded neighbor/duplicate claim, not a whole-world census or all command variants.',
        'The original no-addon client uses ChatScreen, the den with one native key, the native first-room choice and native R input. Usability ends at a matching active battle; no new victory, reward, exit or reconnect claim is made. Those successful cases keep their original run and candidate scope.',
        'All 487 files of run 47002146473 remain byte-for-byte unchanged under prior-green/, including exact beta.3 fresh-placement, compact, reconnect and natural dimension-policy evidence. Headless generation results still have no screenshot.',
        'The fresh synthetic fixture disables natural generation and ordinary breaking. It does not import or infer a live/private/archived preset. No End, Aether, Eternal Starlight or custom Carry On parity claim; official approved Carry On 2.2.6 is only an unchanged fixture dependency.',
        'Original PNGs, result JSON and allowlisted diagnostics only. No worlds, player storage, private configuration, credentials or upstream JAR/assets are bundled. No production source, packaged JAR, dependency pin or deployment changed.'
    ]
    index={'schema_version':18,'artifact':'Raid-Den-Keeper-Controls-test-evidence','current_run':current,'jar':reuse['jar'],
           'original_build':reuse['original_build'],'prior_green':reuse['source'],'prior_files_unchanged':487,
           'occupied_update_complete':not warnings,'manual_spawn_complete_reused':True,'dimension_boundary_complete_reused':True,'reconnect_complete_reused':True,
           'compact_visual_complete_reused':True,'ui_complete_reused':True,'runtime_identities':identities,
           'occupied_update':outcome,'screenshots':screenshots,'files':files,'warnings':warnings,'limitations':limits}
    (output/'index.json').write_text(json.dumps(index,indent=2)+'\n')
    lines=['# Raid Keeper beta.3 native occupied-update evidence','',f"Hosted run: {current['run_url']}",
           f"Fixture commit: `{current['commit']}`. Occupied update complete: **{not warnings}**.",'',
           f"Exact unchanged JAR: `{reuse['jar']['filename']}` — {reuse['jar']['bytes']:,} bytes; SHA-256 `{reuse['jar']['sha256']}`.",'',
           '## Original captures','','| Original capture | Actual scope | Validated |','| --- | --- | --- |']
    for c in screenshots:lines.append(f"| [{c['screenshot']}]({c['path']}) | {c.get('scope','').replace('|','/')} | {c['original_file_validated']} |")
    lines += ['', '## Reused evidence and limits','', '[Prior canonical evidence](prior-green/EVIDENCE.md) preserves all 487 original files with their actual run, commit and candidate provenance.','']+['- '+s for s in limits]
    if warnings:lines += ['','## Unresolved findings','']+['- '+s for s in warnings]
    lines += ['','Native command/volume observations, runtime identity and original client inputs are in index.json and the unchanged raw reports. SHA256SUMS covers every bundled file except itself.','']
    (output/'EVIDENCE.md').write_text('\n'.join(lines))
    (output/'SHA256SUMS').write_text('\n'.join(sorted(f'{digest(path)}  {relative.as_posix()}' for path,relative in safe_files(output)))+'\n')
    print(json.dumps({'occupied_update_complete':not warnings,'prior_files_unchanged':487,'original_captures':len(screenshots),'warnings':warnings},indent=2))
    if conclusion=='success':require(not warnings,'Runtime succeeded but evidence validation is incomplete')


if __name__=='__main__':main()
