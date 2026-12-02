"""One honest batch: prior greens, completed manual subcases, new adventure originals."""
from __future__ import annotations
import argparse
from datetime import datetime, timezone
import json
import os
from pathlib import Path
from collect_live_evidence import copy, digest, read, require, safe_files
from collect_adventure_evidence import ADVENTURE_PNG, ARTIFACT, MODS, RAID_CHECKS, kind

ROOT=Path(__file__).resolve().parents[1]
CAPTURES=ADVENTURE_PNG|{"adventure-03-next-boss-entry.png"}
HASHES={"cobblemon":"89306baca7b4332fc4dcc448507b45ca0133254c70f77990a63c500ed9a7b863","cobblemonraiddens":"d3926cfcd26af4a35fd1382fe0bb48de915dba87a84741c9ebe2e593a730616b","carryon":"d4f9576b6593db9486a89d35c1d84c31ee89141d99dbae2aa470350ab53c4e09"}

def main():
    parser=argparse.ArgumentParser(description=__doc__)
    for name in ("prior","manual","new","output"):parser.add_argument("--"+name,type=Path,required=True)
    args=parser.parse_args()
    require(os.environ.get("GITHUB_ACTIONS")=="true","Consolidation is hosted-only")
    current={"repository":os.environ["GITHUB_REPOSITORY"],"run_id":os.environ["GITHUB_RUN_ID"],"commit":os.environ["GITHUB_SHA"]}
    current["run_url"]=f"https://github.com/{current['repository']}/actions/runs/{current['run_id']}"
    prior_reuse=read(ROOT/"build/adventure-prior-reuse.json");manual_reuse=read(ROOT/"build/native-manual-reuse.json")
    for reuse in (prior_reuse,manual_reuse):require(reuse.get("verified") is True and reuse.get("original_files_unchanged") is True and reuse.get("current_run")==current,"Original reuse not verified for this run")
    require(manual_reuse.get("manual_parity_equal") is True,"Native manual parity not established")
    output=args.output.resolve();sources=[args.prior.resolve(),args.manual.resolve(),args.new.resolve()]
    require(all(p!=output and p not in output.parents and output not in p.parents for p in sources),"Output must be separate")
    require(not output.exists() or not any(output.iterdir()),"Output is not empty");output.mkdir(parents=True,exist_ok=True)
    files=[];warnings=[]
    for source,reuse,label in ((sources[0],prior_reuse,"prior-green"),(sources[1],manual_reuse,"manual-original-run")):
        expected={f["path"]:f for f in reuse["validated_files"]};seen=set()
        for path,relative in safe_files(source):
            name=relative.as_posix();pin=expected.get(name,{})
            require(digest(path)==pin.get("sha256") and path.stat().st_size==pin.get("bytes"),"Original bytes changed after reuse validation")
            files.append(copy(path,relative,label,output,"unchanged-original-evidence"));seen.add(name)
        require(seen==set(expected),"Original file missing")
    for name in ("adventure-prior-reuse.json","native-manual-reuse.json"):
        files.append(copy(ROOT/"build"/name,Path(name),"provenance",output,"reuse-validation"))
    for path,relative in safe_files(sources[2]):
        category=kind(relative)
        if relative.as_posix()=="candidate/screenshots/adventure-03-next-boss-entry.png":category="original-in-game-screenshot"
        if relative.name in {"client-entry-inputs.json","client-flow-progress.json"}:category="result"
        if category:files.append(copy(path,relative,"adventure-continuation",output,category))
    def report(name,required=True):
        path=output/"adventure-continuation/candidate"/name
        if path.is_file():return read(path)
        if required:warnings.append(f"Missing {name}; no pass inferred")
        return {}
    client=report("client-results.json");server=report("server-results.json");launch=report("launch-result.json");progress=report("client-progress.json",False)
    identities={}
    for side,value in (("client",client),("server",server)):
        if not (value.get("passed") is True and value.get("mode")=="candidate" and value.get("manual_checks_reused_from_run")==manual_reuse["source"]["run_id"] and all(value.get(k)==v for k,v in current.items())):warnings.append(f"{side}: incomplete/failed or wrong provenance: {value.get('error','no final result')}")
        identity=value.get("runtime_identity") or {};mods=identity.get("loaded_mods") or {}
        valid=identity.get("verified") is True and identity.get("java",{}).get("matches_deployed_runtime") is True
        valid=valid and all(mods.get(k,{}).get("version")==v for k,v in MODS.items()) and all(mods.get(k,{}).get("sha256")==v for k,v in HASHES.items())
        if side=="server":
            jar=identity.get("packaged_jar",{});valid=valid and all(jar.get(k)==v for k,v in prior_reuse["jar"].items()) and all(jar.get(k) is True for k in ("origin_matches_expected","resources_verified","tests_excluded"))
            expected={"exact_runtime","real_no_addon_connection"}
            if server.get("manual_parity")!={}:warnings.append("Completed manual cases were unexpectedly executed again")
        else:
            valid=valid and identity.get("keeper_absent") is True and "raidkeeper" not in mods and len(identity.get("absent_resources",{}))==5 and all(identity.get("absent_resources",{}).values())
            expected=RAID_CHECKS|{"independent_server_completion"}
            if client.get("native_chat_commands")!=["crd dens 8 200 8 boss cobblemonraiddens:aerodactyl NONE false"]:warnings.append("Adventure-only native setup sequence differs")
        identities[side]={"validated":bool(valid),"runtime_identity":identity}
        if not valid:warnings.append(f"{side}: exact runtime or product presence/absence unverified")
        actual={c.get("check") for c in value.get("checks",[]) if c.get("status")=="passed"}
        if actual!=expected:warnings.append(f"{side}: expected checks differ; missing {sorted(expected-actual)}")
    if not (launch.get("passed") is True and launch.get("client_exit_code")==0 and launch.get("server_exit_code")==0 and launch.get("run_id")==current["run_id"] and launch.get("commit")==current["commit"] and launch.get("manual_evidence_source_run")==manual_reuse["source"]["run_id"]):warnings.append("New hosted launcher did not establish both clean exits and manual reuse")
    scenarios=[];seen=set()
    for scenario in (client if client.get("scenarios") else progress).get("scenarios",[]):
        name=scenario.get("screenshot");relative=f"adventure-continuation/candidate/screenshots/{name}"
        matches=[f for f in files if f["path"]==relative and f["kind"]=="original-in-game-screenshot"]
        valid=name in CAPTURES and name not in seen and len(matches)==1 and all(matches[0][k]==scenario.get(k) for k in ("sha256","bytes"))
        valid=valid and scenario.get("client_connected") is True and scenario.get("client_product_present") is False and scenario.get("server_product_present") is True and scenario.get("server_product_sha256")==prior_reuse["jar"]["sha256"] and all(scenario.get(k)==v for k,v in current.items())
        if valid:seen.add(name)
        else:warnings.append(f"New original capture/provenance unverified: {name}")
        scenarios.append({**scenario,"path":relative if matches else None,"original_file_validated":bool(valid),"tested_server_jar":prior_reuse["jar"],"reused":False})
    if seen!=CAPTURES:warnings.append(f"Missing new original screenshots: {sorted(CAPTURES-seen)}")
    manual_scenarios=[{**s,"path":"manual-original-run/"+s["source_path"]} for s in manual_reuse["screenshots"]]
    raid=server.get("final_state",{}).get("raid",{})
    if not (raid.get("completed") is True and raid.get("instance_count")==3 and len(raid.get("instances",[]))==3 and len(raid.get("native_choices",[]))==2 and raid.get("recovery_node_completed") is True
            and all(i.get("state")=="SUCCESS" and all(i.get(k) is True for k in ("battle_started","send_out","damage_observed")) for i in raid.get("instances",[]))
            and raid.get("den_clears")==1 and raid.get("ball_count")==3 and raid.get("key_count")==0 and raid.get("pouch_uses")==1
            and raid.get("new_pc_species")==["cobblemon:aerodactyl"] and all(raid.get(k) is True for k in ("native_victory","party_restored","returned_home","region_cleaned","den_retained","loot_received"))):warnings.append("Complete native three-battle adventure, reward, return or cleanup not established")
    inputs=report("client-battle-inputs.json");entries=report("client-entry-inputs.json")
    if len({v.get("battle_id") for v in inputs.get("inputs",[])})!=3:warnings.append("Actual client battle inputs for all three battles not established")
    if len({v.get("boss_entity") for v in entries.get("entries",[])})!=3:warnings.append("Actual native R entry observations for all three bosses not established")
    conclusion=os.environ.get("KEEPER_ADVENTURE_JOB_CONCLUSION","unknown")
    if conclusion!="success":warnings.append(f"New hosted job concluded {conclusion}")
    limits=[
        "The real active Unyielding preset remains unverified and untouched. No current or archived preset/datapack was read or inferred. Fresh fixture controls are explicitly enable_spawning=false, can_break=false, reset_time=3, reset_mode=GAME_TIME, with native defaults elsewhere.",
        "Manual parity is reused from completed subcases in run 46850491235, which later FAILED during a separate adventure. Seven native creation/replacement/reset/respawn/permission states match across no-Keeper and packaged-Keeper servers. Ten original manual screenshots retain that run and commit; the failed adventure's six partial screenshots are preserved but are not proof of completion.",
        "Only the unfinished adventure executes in this run. The single native /crd dens command creates its fresh setup den; no manual baseline, timer test or earlier independent green scenario is repeated.",
        "The actual no-addon client uses the unmodified native Aerodactyl fossil adventure, both random fossil-tag choices, native recovery and final boss. A supplied legal level-100 Arceus is setup, not a pack-balance/player-progression claim. The driver uses native UI/key inputs and does not assign bosses, inject battle outcomes or give rewards.",
        "The native R input may first recall an owned Pokemon obstructing the boss. Spaced attempts and passive entity observations are recorded; a key press itself is never treated as a successful challenge. Independent client/server battle UUIDs, native send-out, damage and SUCCESS are required.",
        "Exact approved official Carry On 2.2.6 remains loaded. Its already-passing interactions are reused. The separately observed custom live stacking/portal-fix binary is not imported, published or runtime-certified.",
        "Earlier headless, restart, optional dimension/claims, operator-screen, ordinary raid and Carry On evidence is preserved byte for byte. Headless checks have logs/results and no screenshots; disconnected visual demos retain their actual original run and scope.",
        "No live/TEST/local game/build, paid runner, deployment, merge, release or new repository/public input is used. Only original synthetic-fixture captures and allowlisted reports/logs are included; no saved worlds, real player data, secrets or asset archives."
    ]
    index={"schema_version":7,"artifact_name":ARTIFACT,"generated_at_utc":datetime.now(timezone.utc).isoformat(),"current_run":current,"adventure_job_conclusion":conclusion,
           "adventure_complete":not warnings,"manual_parity_equal":True,"jar":{**prior_reuse["jar"],"original_build":prior_reuse["original_build"]},
           "prior":{"source":prior_reuse["source"],"files_preserved":len(prior_reuse["validated_files"]),"unchanged":True},
           "manual":{"source":manual_reuse["source"],"cases":manual_reuse["manual_cases"],"screenshots":manual_scenarios,"original_run_conclusion":"failure","completed_subcases_reused":True},
           "native_adventure":{"identities":identities,"client_report":client,"server_report":server,"launch_report":launch,"screenshots":scenarios,"entry_observations":entries,"battle_inputs":inputs},
           "limitations":limits,"warnings":warnings,"files":files}
    (output/"index.json").write_text(json.dumps(index,indent=2)+"\n")
    lines=["# No-addon adventure continuation and reused native manual parity","",f"Current run: {current['run_url']}","",f"Fixture commit: `{current['commit']}`.","",f"New adventure complete: **{not warnings}**. Reused manual parity: **True**.","","## Exact unchanged candidate","",f"`{prior_reuse['jar']['filename']}` — {prior_reuse['jar']['bytes']:,} bytes; SHA-256 `{prior_reuse['jar']['sha256']}`.","",f"Original build: {prior_reuse['original_build']['run_url']} at `{prior_reuse['original_build']['commit']}`.","","## Original in-game evidence","","| Source run | Scenario | Scope | Bytes/provenance validated |","| --- | --- | --- | --- |"]
    for s in manual_scenarios+scenarios:
        label=f"[{s['screenshot']}]({s['path']})" if s.get("path") else str(s.get("screenshot"))
        scope=str(s.get("scope","")).replace("|","\\|").replace("\n"," ")
        lines.append(f"| [{s.get('run_id')}]({s.get('run_url')}) | {s.get('mode')}: {label} | {scope} | {s['original_file_validated']} |")
    lines += ["","## Reused evidence and scope","",f"All {len(prior_reuse['validated_files'])} prior green files remain unchanged under `prior-green/`. [Original prior evidence index](prior-green/EVIDENCE.md). All {len(manual_reuse['validated_files'])} files from the earlier partial attempt remain unchanged under `manual-original-run/`.",""]+["- "+s for s in limits]
    if warnings:lines += ["","## Incomplete or failed checks",""]+["- "+s for s in warnings]
    lines += ["","Exact runtime: Minecraft 1.21.1, NeoForge 21.1.249, Temurin 21.0.13.1+2-LTS, Cobblemon 1.8.4+1.21.1, Raid Dens 0.14.2+1.21.1 and official Carry On 2.2.6. Full runtime hashes, native states, client inputs and screenshot provenance are retained in index.json and the original reports.","","SHA256SUMS covers every bundled file except itself.",""]
    (output/"EVIDENCE.md").write_text("\n".join(lines))
    (output/"SHA256SUMS").write_text("\n".join(sorted(f"{digest(path)}  {relative.as_posix()}" for path,relative in safe_files(output)))+"\n")
    print(json.dumps({"artifact":ARTIFACT,"adventure_complete":not warnings,"manual_parity_equal":True,"new_original_screenshots":len(scenarios),"reused_manual_screenshots":len(manual_scenarios),"warnings":warnings},indent=2))

if __name__=="__main__":main()
