"""Preserve prior original bytes; consolidate one ordinary den removal and reconnect."""
import argparse
import json
import os
from pathlib import Path
from collect_live_evidence import BLOCKED, copy, digest, read, require, safe_files
from collect_adventure_evidence import MODS, kind
from collect_adventure_continuation import HASHES

ROOT = Path(__file__).resolve().parents[1]
SCENARIO = 'manual_removal_reconnect'
CAPTURES = {'removal-01-before.png', 'removal-02-removed.png', 'removal-03-reconnected.png'}
CHECKS = {'client': {'native_manual_den_removal', 'same_profile_reconnect_no_ghost_den', 'independent_server_completion'},
          'server': {'exact_runtime', 'real_no_addon_connection', 'manual_den_removal_reconnect'}}
INPUTS = ['before_native_mining', 'native_left_mouse_press', 'native_left_mouse_release',
          'removed_before_disconnect', 'native_disconnect_button', 'offline_observed',
          'native_connect_screen', 'reconnected_without_ghost_den', 'completed']


def main():
    p = argparse.ArgumentParser(description=__doc__)
    for name in ('prior','new','output'): p.add_argument('--'+name,type=Path,required=True)
    a = p.parse_args()
    require(os.environ.get('GITHUB_ACTIONS') == 'true', 'Hosted-only consolidation')
    current = {'repository':os.environ['GITHUB_REPOSITORY'],'run_id':os.environ['GITHUB_RUN_ID'],'commit':os.environ['GITHUB_SHA']}
    current['run_url'] = f"https://github.com/{current['repository']}/actions/runs/{current['run_id']}"
    reuse = read(ROOT/'build/removal-reconnect-prior-reuse.json')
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
    require(len(files) == len(expected) == 513, 'Prior batch incomplete')
    files.append(copy(ROOT/'build/removal-reconnect-prior-reuse.json',Path('removal-reconnect-prior-reuse.json'),'provenance',output,'reuse-validation'))
    for path,relative in safe_files(new):
        if any(s.startswith('.') or s.lower() in BLOCKED for s in relative.parts): continue
        category = kind(relative)
        if relative.parts[:2] == ('candidate','screenshots') and relative.name in CAPTURES: category = 'original-in-game-screenshot'
        if relative.name in {'client-removal-reconnect-inputs.json','server-removal-reconnect.json'}: category = 'result'
        if category: files.append(copy(path,relative,'removal-reconnect-client',output,category))
    def report(name,required=True):
        path = output/'removal-reconnect-client/candidate'/name
        if path.is_file(): return read(path)
        if required: warnings.append('Missing '+name+'; no pass inferred')
        return {}
    client,server,launch,progress = report('client-results.json'),report('server-results.json'),report('launch-result.json'),report('client-progress.json',False)
    identities = {}
    for side,value in (('client',client),('server',server)):
        if not (value.get('passed') is True and value.get('scenario') == SCENARIO and all(value.get(k) == v for k,v in current.items())):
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
            if value.get('native_chat_commands') != [] or value.get('fixture_setup_commands') != 2:
                warnings.append('Unexpected command sequence; only initial setup and final certification are allowed')
        identities[side] = {'validated':bool(valid),'runtime_identity':identity}
        if not valid: warnings.append(side+': exact runtime/product presence not validated')
        actual = {c.get('check') for c in value.get('checks',[]) if c.get('status') == 'passed'}
        if actual != CHECKS[side]: warnings.append(side+': required checks differ: '+str(sorted(CHECKS[side]-actual)))
    if not (launch.get('passed') is True and launch.get('client_exit_code') == launch.get('server_exit_code') == 0
            and launch.get('product_sha256') == reuse['jar']['sha256'] and launch.get('scenario') == SCENARIO
            and launch.get('run_id') == current['run_id'] and launch.get('commit') == current['commit']): warnings.append('Hosted launcher did not establish clean completion of this exact case')
    screenshots,seen = [],set()
    for capture in (client if client.get('scenarios') else progress).get('scenarios',[]):
        name = capture.get('screenshot'); relative = f'removal-reconnect-client/candidate/screenshots/{name}'
        matches = [f for f in files if f['path'] == relative and f['kind'] == 'original-in-game-screenshot']
        valid = name in CAPTURES and name not in seen and len(matches) == 1 and all(matches[0][k] == capture.get(k) for k in ('bytes','sha256'))
        valid = valid and capture.get('client_connected') is True and capture.get('client_product_present') is False and capture.get('server_product_present') is True
        valid = valid and capture.get('server_product_sha256') == reuse['jar']['sha256'] and capture.get('scenario') == SCENARIO and all(capture.get(k) == v for k,v in current.items())
        if valid: seen.add(name)
        else: warnings.append('Original capture/provenance not validated: '+str(name))
        screenshots.append({**capture,'path':relative if matches else None,'original_file_validated':bool(valid),'tested_server_jar':reuse['jar']})
    if seen != CAPTURES: warnings.append('Missing original captures: '+str(sorted(CAPTURES-seen)))
    outcome = server.get('final_state',{}).get('raid',{}).get('removal',{})
    expected = {'completed':True, 'seed_ready':True, 'seed_boss':'cobblemonraiddens:magikarp',
                'seed_natural':True, 'seed_adventure':False, 'seed_in_progress':False, 'seed_players':0, 'seed_can_reset':False,
                'target':'8,200,8', 'dimension':'minecraft:overworld', 'scan_bounds':'x=0..16,y=199..205,z=0..16',
                'scanned_blocks':2023, 'neighbor_blocks':2022, 'before_den_blocks':1, 'before_den_block_entities':1,
                'den_blocks':0, 'den_block_entities':0, 'source_air':True, 'original_block_entity_removed':True,
                'changed_positions':['8,200,8'], 'neighbors_unchanged':True, 'old_uuid_session_absent':True, 'old_uuid_region_absent':True,
                'natural_generation_disabled':True, 'ordinary_breaking_enabled':True, 'ordinary_player':True, 'same_home':True,
                'world_den_items':0, 'inventory_den_items':0, 'initial_tool_damage':0, 'tool_damage':1, 'tool_count':1,
                'native_break_calls':1, 'logout_count':1, 'reconnect_count':1, 'same_profile_new_connection':True, 'post_input_fixture_mutations':0}
    if not (all(outcome.get(k)==v for k,v in expected.items())
            and all(outcome.get(k,0)>=100 for k in ('pre_disconnect_stable_ticks','offline_server_ticks','post_reconnect_stable_ticks'))
            and len(outcome.get('before_neighbors_sha256',''))==64 and outcome.get('before_neighbors_sha256')==outcome.get('after_neighbors_sha256')
            and outcome.get('before_volume_sha256')!=outcome.get('after_volume_sha256')
            and outcome.get('removed_server_tick',-1)>=outcome.get('break_server_tick',0)>=0):
        warnings.append('One normal removal, unchanged neighbors, zero den/item counts or stable reconnect observations not established')
    events=outcome.get('native_events',[])
    if not (len(events)==3 and [v.get('event') for v in events]==['native_break_event','native_player_logout','native_player_reconnect']
            and len({v.get('profile_uuid') for v in events})==1 and events[0].get('canceled') is False
            and events[0].get('survival') is True and events[0].get('operator') is False and events[0].get('den_uuid')==outcome.get('seed_uuid')
            and events[2].get('same_profile') is True and events[2].get('new_server_player_and_connection') is True
            and events[2].get('offline_server_ticks',0)>=100): warnings.append('Passive native break/logout/login sequence not established')
    input_report=report('client-removal-reconnect-inputs.json'); inputs=input_report.get('inputs',[])
    if not (input_report.get('scenario')==SCENARIO and all(input_report.get(k)==v for k,v in current.items())
            and [v.get('input') for v in inputs]==INPUTS): warnings.append('Actual native mining/disconnect/reconnect input sequence not established')
    by_input={v.get('input'):v for v in inputs}
    for name in ('removed_before_disconnect','reconnected_without_ghost_den','completed'):
        observation=by_input.get(name,{}).get('client_observation',{})
        if not (observation.get('connected') is True and observation.get('volume_loaded') is True and observation.get('scanned_blocks')==2023
                and observation.get('source_air') is True and observation.get('source_block_entity_absent') is True
                and observation.get('den_blocks')==observation.get('den_block_entities')==0 and observation.get('tool_damage')==1
                and observation.get('dimension')=='minecraft:overworld'
                and observation.get('new_connection') is (name!='removed_before_disconnect')):
            warnings.append('Original client chunk/block-entity absence not established at '+name)
    offline=by_input.get('offline_observed',{}).get('client_observation',{})
    if offline.get('connected') is not False: warnings.append('Client was not observed fully disconnected')
    by_name={c.get('screenshot'):c for c in screenshots}
    for name in CAPTURES:
        capture=by_name.get(name,{}); state=capture.get('observed_server_state',{}); r=state.get('raid',{}).get('removal',{})
        before=name=='removal-01-before.png'
        if not (capture.get('screen_class')=='none' and state.get('player',{}).get('operator') is False
                and state.get('den',{}).get('present') is before and r.get('den_blocks')==(1 if before else 0)
                and (before or r.get('source_air') is True) and (name!='removal-03-reconnected.png' or r.get('completed') is True)):
            warnings.append('Original rendered removal sequence differs at '+name)
    fixture=report('fixture-source.json')
    if fixture.get('scenario')!=SCENARIO or fixture.get('explicit_startup_controls')!={'enable_spawning':False,'can_break':True,'reset_time':3,'reset_mode':'GAME_TIME'}:
        warnings.append('Synthetic startup policy differs')
    conclusion=os.environ.get('KEEPER_REMOVAL_RECONNECT_JOB_CONCLUSION','unknown')
    if conclusion!='success': warnings.append('New removal/reconnect job conclusion: '+conclusion)
    limits=[
        'One ordinary Survival player mines one fixture-seeded idle natural Magikarp den with a netherite pickaxe, then uses native PauseScreen Disconnect and same-profile ConnectScreen. The synthetic startup policy enables ordinary breaking and disables natural generation. No removal command, production feature, direct destruction call, repair or respawn is added. Adventure, active-raid and protected-den removal are outside this success case.',
        'Server snapshots cover x=0..16,y=199..205,z=0..16 (2023 positions), with zero den blocks/entities and 2022 unchanged neighbors after removal, at least 100 ticks before logout, at least 100 offline ticks and at least 100 after reconnect. The same profile has a new actual connection and fresh client world/chunks. This is a bounded removal/reconnect check, not a whole-world census, restart or chunk-unload persistence test.',
        'The native natural-den drop rule is zero den items. World/inventory den-item counts stay zero and the single pickaxe incurs exactly one durability use. No raid or reward is initiated; this is not a new lifecycle/reward claim.',
        'All 513 files from successful run 47032445529 remain byte-for-byte unchanged under prior-green/, retaining every original candidate/run/commit and partial/headless scope. No completed update, placement, raid-room reconnect, compact-UI, dimension or earlier lifecycle suite is repeated. Offline server observations are JSON/logs and have no screenshot; three original PNGs show the actual before, removed and reconnected client views.',
        'No private/live/archived preset is imported or inferred, and no custom Carry On or End/Aether/Eternal Starlight parity is claimed. Approved official Carry On 2.2.6 remains a pinned fixture dependency only. No world, real player data, credentials or upstream assets/JARs are bundled. Product sources, exact packaged JAR, dependency pins and deployments remain unchanged.'
    ]
    index={'schema_version':19,'artifact':'Raid-Den-Keeper-Controls-test-evidence','current_run':current,'jar':reuse['jar'],
           'original_build':reuse['original_build'],'prior_green':reuse['source'],'prior_files_unchanged':513,
           'removal_reconnect_complete':not warnings,'occupied_update_complete_reused':True,'manual_spawn_complete_reused':True,
           'dimension_boundary_complete_reused':True,'reconnect_complete_reused':True,'compact_visual_complete_reused':True,'ui_complete_reused':True,
           'runtime_identities':identities,'removal_reconnect':outcome,'screenshots':screenshots,'files':files,'warnings':warnings,'limitations':limits}
    (output/'index.json').write_text(json.dumps(index,indent=2)+'\n')
    lines=['# Raid Keeper beta.3 removal and reconnect evidence','',f"Hosted run: {current['run_url']}",
           f"Fixture commit: `{current['commit']}`. Removal/reconnect complete: **{not warnings}**.",'',
           f"Exact unchanged JAR: `{reuse['jar']['filename']}` — {reuse['jar']['bytes']:,} bytes; SHA-256 `{reuse['jar']['sha256']}`.",'',
           '## Original captures','','| Original capture | Actual scope | Validated |','| --- | --- | --- |']
    for c in screenshots: lines.append(f"| [{c['screenshot']}]({c['path']}) | {c.get('scope','').replace('|','/')} | {c['original_file_validated']} |")
    lines += ['', '## Reused evidence and limits','', '[Prior canonical evidence](prior-green/EVIDENCE.md) preserves all 513 original files with their actual provenance.','']+['- '+s for s in limits]
    if warnings: lines += ['','## Unresolved findings','']+['- '+s for s in warnings]
    lines += ['','Original input/event/state reports and runtime identities accompany the captures. SHA256SUMS covers every bundled file except itself.','']
    (output/'EVIDENCE.md').write_text('\n'.join(lines))
    (output/'SHA256SUMS').write_text('\n'.join(sorted(f'{digest(path)}  {relative.as_posix()}' for path,relative in safe_files(output)))+'\n')
    print(json.dumps({'removal_reconnect_complete':not warnings,'prior_files_unchanged':513,'original_captures':len(screenshots),'warnings':warnings},indent=2))
    if conclusion=='success': require(not warnings,'Runtime succeeded but evidence validation is incomplete')


if __name__=='__main__': main()
