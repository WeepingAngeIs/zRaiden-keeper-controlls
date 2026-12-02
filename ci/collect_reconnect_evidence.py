"""Preserve original prior bytes and consolidate only the new reconnect observations."""
import argparse
import json
import os
from pathlib import Path
from collect_live_evidence import BLOCKED, copy, digest, read, require, safe_files
from collect_adventure_evidence import MODS, kind
from collect_adventure_continuation import HASHES

ROOT = Path(__file__).resolve().parents[1]
CAPTURES = {'reconnect-01-active-raid.png', 'reconnect-02-disconnect-control.png', 'reconnect-03-offline-menu.png',
            'reconnect-04-returned-original-den.png', 'reconnect-05-no-reward.png'}
CHECKS = {'client': {'native_disconnect_offline_observed', 'same_profile_reconnect_clean_return', 'no_duplicate_reward_or_stale_room', 'independent_server_completion'},
          'server': {'exact_runtime', 'real_no_addon_connection', 'active_room_reconnect_cleanup'}}
FLAGS = {'session_absent', 'participant_and_old_join_queue_absent', 'new_join_queue_absent', 'host_request_absent', 'reward_queue_absent',
         'native_close_queue_consumed', 'battle_registry_clear', 'region_removed', 'raid_party_store_removed', 'boss_entity_removed',
         'tracked_room_pokemon_removed', 'original_room_nonplayer_entities_absent', 'same_den_uuid', 'den_unlocked', 'den_active_zero_clears', 'no_reward_ever_observed',
         'returned_to_original_home', 'original_party_restored', 'pc_unchanged', 'inventory_exact', 'ordinary_player'}


def main():
    p = argparse.ArgumentParser(description=__doc__)
    for name in ('prior','new','output'): p.add_argument('--'+name,type=Path,required=True)
    a = p.parse_args()
    require(os.environ.get('GITHUB_ACTIONS') == 'true', 'Hosted-only consolidation')
    current = {'repository':os.environ['GITHUB_REPOSITORY'],'run_id':os.environ['GITHUB_RUN_ID'],'commit':os.environ['GITHUB_SHA']}
    current['run_url'] = f"https://github.com/{current['repository']}/actions/runs/{current['run_id']}"
    reuse = read(ROOT/'build/reconnect-prior-reuse.json')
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
    require(len(files) == len(expected) == 420, 'Prior batch incomplete')
    files.append(copy(ROOT/'build/reconnect-prior-reuse.json',Path('reconnect-prior-reuse.json'),'provenance',output,'reuse-validation'))
    for path,relative in safe_files(new):
        if any(s.startswith('.') or s.lower() in BLOCKED for s in relative.parts): continue
        category = kind(relative)
        if relative.parts[:2] == ('candidate','screenshots') and relative.name in CAPTURES: category = 'original-in-game-screenshot'
        if relative.name in {'client-reconnect-inputs.json','server-reconnect-events.json','client-flow-progress.json'}: category = 'result'
        if category: files.append(copy(path,relative,'reconnect-client',output,category))
    def report(name,required=True):
        path = output/'reconnect-client/candidate'/name
        if path.is_file(): return read(path)
        if required: warnings.append('Missing '+name+'; no pass inferred')
        return {}
    client,server,launch,progress = report('client-results.json'),report('server-results.json'),report('launch-result.json'),report('client-progress.json',False)
    identities = {}
    for side,value in (('client',client),('server',server)):
        if not (value.get('passed') is True and value.get('scenario') == 'raid_room_reconnect' and all(value.get(k) == v for k,v in current.items())):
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
            and launch.get('product_sha256') == reuse['jar']['sha256'] and launch.get('scenario') == 'raid_room_reconnect'
            and launch.get('run_id') == current['run_id'] and launch.get('commit') == current['commit']): warnings.append('Hosted launcher did not establish clean completion of this exact case')
    screenshots,seen = [],set()
    for capture in (client if client.get('scenarios') else progress).get('scenarios',[]):
        name = capture.get('screenshot'); relative = f'reconnect-client/candidate/screenshots/{name}'
        matches = [f for f in files if f['path'] == relative and f['kind'] == 'original-in-game-screenshot']
        valid = name in CAPTURES and name not in seen and len(matches) == 1 and all(matches[0][k] == capture.get(k) for k in ('bytes','sha256'))
        valid = valid and capture.get('client_connected') is (name != 'reconnect-03-offline-menu.png') and capture.get('client_product_present') is False and capture.get('server_product_present') is True
        valid = valid and capture.get('server_product_sha256') == reuse['jar']['sha256'] and capture.get('scenario') == 'raid_room_reconnect' and all(capture.get(k) == v for k,v in current.items())
        if valid: seen.add(name)
        else: warnings.append('Original capture/provenance not validated: '+str(name))
        screenshots.append({**capture,'path':relative if matches else None,'original_file_validated':bool(valid),'tested_server_jar':reuse['jar']})
    if seen != CAPTURES: warnings.append('Missing original captures: '+str(sorted(CAPTURES-seen)))
    outcome = server.get('final_state',{}).get('raid',{}).get('reconnect',{})
    clean = outcome.get('clean_return',{}); events = outcome.get('native_connection_events',[])
    if not (outcome.get('completed') is True and outcome.get('logout_count') == outcome.get('reconnect_count') == 1
            and outcome.get('offline_server_ticks',0) >= 100 and outcome.get('post_start_fixture_mutations') == 0
            and outcome.get('reward_ever_observed') is False and outcome.get('battle_started') is True and outcome.get('send_out') is True
            and all(outcome.get('current_cleanup',{}).get(k) is True and clean.get(k) is True for k in FLAGS)
            and clean.get('stable_server_ticks',0) >= 100 and clean.get('home_distance_squared',999) < 4
            and clean.get('inventory') == {'cobblemon:poke_ball':4} and outcome.get('initial_keys') == 1):
        warnings.append('Complete native reconnect, home/party/reward and stable cleanup evidence not established')
    if not (len(events) == 2 and [e.get('event') for e in events] == ['native_player_logout','native_player_reconnect']
            and events[0].get('profile_uuid') == events[1].get('profile_uuid') and all(e.get('operator') is False for e in events)
            and events[1].get('new_server_player_and_connection') is True and events[1].get('offline_server_ticks',0) >= 100
            and events[1].get('dimension') == 'minecraft:overworld' and events[0].get('last_active_observation',{}).get('battle_id') == outcome.get('battle_id')):
        warnings.append('Same-profile real logout/login events not established')
    entities = outcome.get('tracked_room_pokemon',[])
    if len(entities) < 2 or not all(e.get('removed') is True for e in entities): warnings.append('Tracked original room Pokemon cleanup not established')
    conclusion = os.environ.get('KEEPER_RECONNECT_JOB_CONCLUSION','unknown')
    if conclusion != 'success': warnings.append('New reconnect job conclusion: '+conclusion)
    limits = ['Only one ordinary no-addon client, one first-room solo raid and a deliberate native Disconnect/reconnect. Not abrupt network loss, server restart, multiple players, all node types or a second reentry raid.',
              'The exact beta.3 product archive is reused unchanged. Prior beta.2 gameplay and headless results retain their original version/run scope; they were not executed again.',
              'The compact tooltip case remains closed by run 46969521642; its original 98% gate and captures are unchanged.',
              'Offline server cleanup is JSON/log evidence and has no in-game screenshot. The disconnected-menu image proves only the client/menu state.',
              'No live/private preset is imported or inferred. No custom Carry On parity claim. Official approved Carry On 2.2.6 is present only as a pre-existing fixture dependency.',
              'Only result JSON, original rendered PNGs and allowlisted diagnostics are bundled. Worlds, player storage, credentials, config dumps and upstream JAR/assets are excluded.']
    index = {'schema_version':15,'artifact':'Raid-Den-Keeper-Controls-test-evidence','current_run':current,'jar':reuse['jar'],
             'original_build':reuse['original_build'],'prior_green':reuse['source'],'prior_files_unchanged':420,
             'reconnect_complete':not warnings,'ui_complete_reused':True,'compact_visual_complete_reused':True,
             'runtime_identities':identities,'reconnect':outcome,'screenshots':screenshots,'files':files,'warnings':warnings,'limitations':limits}
    (output/'index.json').write_text(json.dumps(index,indent=2)+'\n')
    lines = ['# Raid Keeper beta.3 reconnect evidence','',f"Hosted run: {current['run_url']}",f"Fixture commit: `{current['commit']}`. Reconnect complete: **{not warnings}**.",'',
             f"Exact unchanged JAR: `{reuse['jar']['filename']}` — {reuse['jar']['bytes']:,} bytes; SHA-256 `{reuse['jar']['sha256']}`.",'',
             '## Original captures','','| Original capture | Actual scope | Validated |','| --- | --- | --- |']
    for c in screenshots: lines.append(f"| [{c['screenshot']}]({c['path']}) | {c.get('scope','').replace('|','/')} | {c['original_file_validated']} |")
    lines += ['', '## Reused evidence and limits','', '[Prior canonical evidence](prior-green/EVIDENCE.md) retains all 420 original files and their original run/commit/candidate provenance.','']+['- '+s for s in limits]
    if warnings: lines += ['','## Unresolved findings','']+['- '+s for s in warnings]
    lines += ['','Detailed native connection events, inventory, room entities and runtime identity are in index.json and the unmodified raw reports. SHA256SUMS covers every bundled file except itself.','']
    (output/'EVIDENCE.md').write_text('\n'.join(lines))
    (output/'SHA256SUMS').write_text('\n'.join(sorted(f'{digest(path)}  {relative.as_posix()}' for path,relative in safe_files(output)))+'\n')
    print(json.dumps({'reconnect_complete':not warnings,'prior_files_unchanged':420,'original_captures':len(screenshots),'warnings':warnings},indent=2))
    if conclusion == 'success': require(not warnings,'Runtime succeeded but evidence validation is incomplete')


if __name__ == '__main__': main()
