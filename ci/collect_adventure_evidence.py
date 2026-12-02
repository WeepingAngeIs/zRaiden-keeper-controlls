"""Consolidate immutable prior greens with native parity/adventure originals only."""
from __future__ import annotations
import argparse
from datetime import datetime, timezone
import json
import os
from pathlib import Path
from collect_live_evidence import BLOCKED, copy, digest, read, require, safe_files

ROOT=Path(__file__).resolve().parents[1]
ARTIFACT="Raid-Den-Keeper-Controls-test-evidence"
MANUAL={"created","replaced","restored","reset_manual","respawn_timer","denied_replace","denied_reset"}
MANUAL_PNG={"manual-01-native-create.png","manual-02-native-replacement.png","manual-03-native-reset-clears.png","manual-04-native-timer-respawn.png","manual-05-ordinary-player-denied.png"}
ADVENTURE_PNG={"adventure-01-native-den-and-key.png","adventure-02-native-host-and-arena.png","adventure-03-choice-1.png","adventure-03-choice-2.png","adventure-04-battle-1.png","adventure-04-battle-2.png","adventure-04-battle-3.png","adventure-05-native-move-controls.png","adventure-06-native-final-victory.png","adventure-07-native-reward-inventory.png","adventure-08-native-return-and-den.png","adventure-09-native-pouch-loot.png"}
MODS={"minecraft":"1.21.1","neoforge":"21.1.249","cobblemon":"1.8.4+1.21.1","cobblemonraiddens":"0.14.2+1.21.1","carryon":"2.2.6"}
SERVER_CHECKS={"exact_runtime","real_no_addon_connection"}|{"native_"+x for x in MANUAL}
CLIENT_CHECKS={"native_manual_controls","independent_server_completion"}
RAID_CHECKS={"no_addon_native_adventure_host","no_addon_three_native_battles","no_addon_native_adventure_rewards","no_addon_complete_adventure"}

def kind(relative):
    if any(p.startswith(".") or p.lower() in BLOCKED for p in relative.parts):return None
    if len(relative.parts)==3 and relative.parts[0] in {"baseline","candidate"} and relative.parts[1]=="screenshots" and relative.name in MANUAL_PNG|ADVENTURE_PNG:return "original-in-game-screenshot"
    allowed={"client-results.json","client-progress.json","client-battle-inputs.json","server-results.json","server-state.json","fixture-source.json","launch-result.json","adventure-baseline-launches.json","adventure-candidate-launches.json","packaged-runtime-target.json"}
    if relative.name in allowed:return "result"
    if relative.name.startswith("runtime-identity-") and relative.suffix==".json":return "runtime-identity"
    if relative.name=="dependencies.sha256":return "dependency-checksums"
    if relative.name.endswith((".log",".log.gz")):return "log"
    if "crash-reports" in relative.parts and relative.suffix==".txt":return "crash-report"
    return None

def main():
    parser=argparse.ArgumentParser(description=__doc__)
    for name in ("prior","new","output"):parser.add_argument("--"+name,type=Path,required=True)
    args=parser.parse_args()
    require(os.environ.get("GITHUB_ACTIONS")=="true","Evidence consolidation is hosted-only")
    current={"repository":os.environ["GITHUB_REPOSITORY"],"run_id":os.environ["GITHUB_RUN_ID"],"commit":os.environ["GITHUB_SHA"]}
    current["run_url"]=f"https://github.com/{current['repository']}/actions/runs/{current['run_id']}"
    pins=read(ROOT/"ci/adventure-evidence-source.json");reuse_path=ROOT/"build/adventure-prior-reuse.json";reuse=read(reuse_path)
    require(reuse.get("verified") is True and reuse.get("original_files_unchanged") is True and reuse.get("current_run")==current,"Prior green reuse not verified")
    prior,new,output=args.prior.resolve(),args.new.resolve(),args.output.resolve()
    require(all(p!=output and p not in output.parents and output not in p.parents for p in (prior,new)),"Evidence output must be separate")
    require(not output.exists() or not any(output.iterdir()),"Output is not empty");output.mkdir(parents=True,exist_ok=True)
    files=[];warnings=[]
    validated={v["path"]:v for v in reuse["validated_files"]}
    for path,relative in safe_files(prior):
        expected=validated.get(relative.as_posix())
        require(expected and digest(path)==expected["sha256"] and path.stat().st_size==expected["bytes"],"Prior bytes changed")
        files.append(copy(path,relative,"prior-green",output,"unchanged-prior-evidence"))
    require(len(files)==len(validated)==pins["prior_file_count"],"Prior canonical evidence incomplete")
    files.append(copy(reuse_path,Path("adventure-prior-reuse.json"),"provenance",output,"reuse-validation"))
    for path,relative in safe_files(new):
        category=kind(relative)
        if category:files.append(copy(path,relative,"native-adventure",output,category))
    def report(mode,name,required=True):
        path=output/"native-adventure"/mode/name
        if path.is_file():return read(path)
        if required:warnings.append(f"{mode}: missing {name}; no pass inferred")
        return {}
    modes={};scenarios=[]
    for mode in ("baseline","candidate"):
        client=report(mode,"client-results.json");server=report(mode,"server-results.json");launch=report(mode,"launch-result.json");progress=report(mode,"client-progress.json",False)
        identities={}
        for side,value in (("client",client),("server",server)):
            if value.get("passed") is not True or value.get("mode")!=mode or any(value.get(k)!=v for k,v in current.items()):warnings.append(f"{mode}/{side}: incomplete/failed or wrong provenance: {value.get('error','no final result')}")
            identity=value.get("runtime_identity") or {};mods=identity.get("loaded_mods") or {}
            valid=identity.get("verified") is True and all(mods.get(k,{}).get("version")==v for k,v in MODS.items()) and identity.get("java",{}).get("matches_deployed_runtime") is True
            exact_hashes={"cobblemon":"89306baca7b4332fc4dcc448507b45ca0133254c70f77990a63c500ed9a7b863","cobblemonraiddens":"d3926cfcd26af4a35fd1382fe0bb48de915dba87a84741c9ebe2e593a730616b","carryon":"d4f9576b6593db9486a89d35c1d84c31ee89141d99dbae2aa470350ab53c4e09"}
            valid=valid and all(mods.get(k,{}).get("sha256")==v for k,v in exact_hashes.items())
            if side=="server" and mode=="candidate":
                jar=identity.get("packaged_jar",{});valid=valid and all(jar.get(k)==v for k,v in reuse["jar"].items()) and all(jar.get(k) is True for k in ("origin_matches_expected","resources_verified","tests_excluded"))
            else:valid=valid and identity.get("keeper_absent") is True and "raidkeeper" not in mods
            if side=="client":valid=valid and len(identity.get("absent_resources",{}))==5 and all(identity.get("absent_resources",{}).values())
            identities[side]={"validated":bool(valid),"runtime_identity":identity}
            if not valid:warnings.append(f"{mode}/{side}: exact runtime or expected product presence/absence unverified")
            expected=SERVER_CHECKS if side=="server" else CLIENT_CHECKS|(RAID_CHECKS if mode=="candidate" else set())
            actual={v.get("check") for v in value.get("checks",[]) if v.get("status")=="passed"}
            if expected!=actual:warnings.append(f"{mode}/{side}: expected checks differ; missing {sorted(expected-actual)}")
        if not (launch.get("passed") is True and launch.get("mode")==mode and launch.get("client_exit_code")==0 and launch.get("server_exit_code")==0 and launch.get("run_id")==current["run_id"] and launch.get("commit")==current["commit"]):warnings.append(f"{mode}: hosted launcher did not establish both clean exits")
        if set(server.get("manual_parity",{}))!=MANUAL:warnings.append(f"{mode}: manual observations incomplete")
        expected=MANUAL_PNG|(ADVENTURE_PNG if mode=="candidate" else set());seen=set()
        for scenario in (client if client.get("scenarios") else progress).get("scenarios",[]):
            name=scenario.get("screenshot");relative=f"native-adventure/{mode}/screenshots/{name}"
            matches=[f for f in files if f["path"]==relative and f["kind"]=="original-in-game-screenshot"]
            valid=name in expected and name not in seen and len(matches)==1 and matches[0]["sha256"]==scenario.get("sha256") and matches[0]["bytes"]==scenario.get("bytes") and scenario.get("client_connected") is True and scenario.get("client_product_present") is False and scenario.get("server_product_present")== (mode=="candidate") and scenario.get("mode")==mode and all(scenario.get(k)==v for k,v in current.items())
            if valid:seen.add(name)
            else:warnings.append(f"{mode}: original capture/provenance unverified: {name}")
            scenarios.append({**scenario,"path":relative if matches else None,"original_file_validated":bool(valid),"tested_server_jar":reuse["jar"] if mode=="candidate" else None,"reused":False})
        if seen!=expected:warnings.append(f"{mode}: missing original screenshots: {sorted(expected-seen)}")
        modes[mode]={"identities":identities,"client_report":client,"server_report":server,"launch_report":launch}
    baseline=modes["baseline"]["server_report"].get("manual_parity",{});candidate=modes["candidate"]["server_report"].get("manual_parity",{})
    parity=bool(baseline) and baseline==candidate
    if not parity:warnings.append("Native manual-control observations differ between the server without Keeper and the exact candidate")
    final=modes["candidate"]["server_report"].get("final_state",{});raid=final.get("raid",{})
    if not (raid.get("completed") is True and raid.get("instance_count")==3 and len(raid.get("native_choices",[]))==2 and raid.get("recovery_node_completed") is True
            and all(i.get("state")=="SUCCESS" and all(i.get(k) is True for k in ("battle_started","send_out","damage_observed")) for i in raid.get("instances",[]))
            and raid.get("den_clears")==1 and raid.get("ball_count")==3 and raid.get("key_count")==0 and raid.get("pouch_uses")==1
            and raid.get("new_pc_species")==["cobblemon:aerodactyl"] and all(raid.get(k) is True for k in ("native_victory","party_restored","returned_home","region_cleaned","den_retained","loot_received"))):warnings.append("Complete native three-battle adventure, reward, return or cleanup not established")
    conclusion=os.environ.get("KEEPER_ADVENTURE_JOB_CONCLUSION","unknown")
    if conclusion!="success":warnings.append(f"New hosted job concluded {conclusion}")
    limits=[
        "No current or archived Unyielding preset/datapack was imported or inferred. Both fresh disposable worlds explicitly use enable_spawning=false, can_break=false, reset_time=3, reset_mode=GAME_TIME; all other native configuration defaults remain. The actual current pack preset is still unverified and untouched.",
        "Manual parity covers native OP2 /crd dens creation and boss replacement, /crd resetclears, ordinary-player denials, and one native GAME_TIME block-entity regeneration. Exhaustion and the short timer are explicit fixture preconditions. It does not certify every cycle mode, removal command, active-session admin mutation or arbitrary movement mod.",
        "The adventure uses the unmodified packaged Aerodactyl definition, both native fossil-tag choices, native recovery and final boss. A strong legal level-100 Arceus is explicitly supplied for deterministic feasibility; this is not a pack-balance, player-progression or statistical sampling result.",
        "The unchanged candidate is installed only on the disposable candidate server. Both real rendered clients omit Keeper; the separate native baseline server also omits Keeper. Screenshots identify their actual mode, run, commit and product presence.",
        "Exact official Carry On 2.2.6 remains loaded as an approved existing fixture input. No new Carry On interaction is repeated. The separately observed custom live player-stacking/portal-fix JAR is not imported, published or runtime-certified.",
        "Previous headless/unit/restart/optional-world, operator-screen, ordinary raid and native Carry On client evidence is reused byte for byte, retaining its original run and scope. Headless checks have logs/results and no screenshots; disconnected visual demos remain separately labeled.",
        "No live/TEST deployment, local game/build, paid runner, merge, release or new repository was used. Only allowlisted synthetic-fixture reports/logs/original PNGs are bundled, without saved worlds, player data, private binaries, secrets or asset archives."
    ]
    index={"schema_version":6,"artifact_name":ARTIFACT,"generated_at_utc":datetime.now(timezone.utc).isoformat(),"current_run":current,
        "adventure_job_conclusion":conclusion,"adventure_complete":not warnings,"manual_parity_equal":parity,"jar":{**reuse["jar"],"original_build":reuse["original_build"]},
        "prior":{"source":pins,"files_preserved":len(validated),"unchanged":True},"native_adventure":{"modes":modes,"screenshots":scenarios},"limitations":limits,"warnings":warnings,"files":files}
    (output/"index.json").write_text(json.dumps(index,indent=2)+"\n")
    lines=["# Native manual parity and no-addon adventure evidence","",f"Run: {current['run_url']}","",f"Tested fixture commit: `{current['commit']}`.","",f"Complete: **{not warnings}**. Native manual parity: **{parity}**.","","## Exact reused candidate","",f"`{reuse['jar']['filename']}` — {reuse['jar']['bytes']:,} bytes; SHA-256 `{reuse['jar']['sha256']}`.","",f"Original build: {reuse['original_build']['run_url']} at `{reuse['original_build']['commit']}`.","","## New original in-game captures","","Each unedited capture identifies the actual native baseline or candidate server. Both clients physically lack Keeper. Reports, rather than images alone, establish NBT, UUID, runtime archives, command denial and completion.","","| Mode | Original capture | Scope | Bytes/provenance validated |","| --- | --- | --- | --- |"]
    for scenario in scenarios:
        label=f"[{scenario['screenshot']}]({scenario['path']})" if scenario.get("path") else str(scenario.get("screenshot"))
        scope=str(scenario.get("scope","")).replace("|","\\|").replace("\n"," ")
        lines.append(f"| {scenario.get('mode')} | {label} | {scope} | {scenario['original_file_validated']} |")
    if not scenarios:lines += ["","No new in-game screenshots were captured; available logs do not establish a visual test."]
    lines += ["","## Reused green evidence","",f"All {len(validated)} files from {pins['run_url']} at `{pins['commit']}` are preserved unchanged under `prior-green/`.","","[Prior evidence and original screenshot provenance](prior-green/EVIDENCE.md). No prior passing scenario was rerun.","","## Runtime and scope","","Every new JVM verifies Minecraft 1.21.1, NeoForge 21.1.249, Temurin 21.0.13.1+2-LTS, Cobblemon 1.8.4+1.21.1, Raid Dens 0.14.2+1.21.1 and the approved official Carry On 2.2.6 archive. Full loaded-mod hashes, original inputs, native states and client/server reports are in index.json and the original mode folders.",""]
    lines += ["- "+s for s in limits]
    if warnings:lines += ["","## Incomplete or failed checks",""]+["- "+s for s in warnings]
    lines += ["","SHA256SUMS covers every bundled file except itself.",""]
    (output/"EVIDENCE.md").write_text("\n".join(lines))
    sums=[f"{digest(path)}  {relative.as_posix()}" for path,relative in safe_files(output)]
    (output/"SHA256SUMS").write_text("\n".join(sorted(sums))+"\n")
    print(json.dumps({"artifact":ARTIFACT,"adventure_complete":not warnings,"manual_parity_equal":parity,"prior_files_preserved":len(validated),"new_original_screenshots":len(scenarios),"warnings":warnings},indent=2))

if __name__=="__main__":main()
