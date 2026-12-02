"""Preserve recovered originals and certify only the corrected native hover capture."""
import argparse
from datetime import datetime,timezone
import json
import os
from pathlib import Path
from collect_live_evidence import BLOCKED,copy,digest,read,require,safe_files
from collect_adventure_evidence import ARTIFACT,MODS,kind
from collect_adventure_continuation import HASHES
from collect_ui_evidence import png_rgb,margins

ROOT=Path(__file__).resolve().parents[1]
CAPTURES={"ui-10-compact-hover-world.png","ui-11-compact-hover-cleared-scrolled.png"}
CLIENT={"real_rendered_client_join","compact_native_hover_cleared","compact_scroll_completed","server_independent_completion"}
SERVER={"exact_packaged_runtime","real_connected_landmark_fixture","visual_config_unchanged"}

def clear_hover(v):
    return (v.get("current_render_observed") is True and v.get("clear_at_noninteractive_strip") is True
            and v.get("window_focused") is True and v.get("native_cursor_normal") is True
            and v.get("observer_mutates_rendering") is False and v.get("screen_render_calls",0)>=12
            and v.get("frame")==v.get("rendered_frame") and v.get("render_mouse_x")==12 and v.get("render_mouse_y")==8
            and abs(v.get("effective_gui_x",-100)-12)<0.1 and abs(v.get("effective_gui_y",-100)-8)<0.1
            and abs(v.get("native_x",-100)-36)<0.1 and abs(v.get("native_y",-100)-24)<0.1
            and v.get("hovered_widgets")==[] and v.get("hit_widgets")==[]
            and v.get("tooltip_requests")==0 and v.get("tooltip_draws")==0)

def main():
    p=argparse.ArgumentParser(description=__doc__)
    for name in ("prior","new","product","failed","output"):p.add_argument("--"+name,type=Path,required=True)
    a=p.parse_args();require(os.environ.get("GITHUB_ACTIONS")=="true" and os.environ.get("RUNNER_ENVIRONMENT")=="github-hosted","Hosted evidence only")
    current={"repository":os.environ["GITHUB_REPOSITORY"],"run_id":os.environ["GITHUB_RUN_ID"],"commit":os.environ["GITHUB_SHA"]};current["run_url"]=f"https://github.com/{current['repository']}/actions/runs/{current['run_id']}"
    reuse=read(ROOT/"build/ui-hover-reuse.json");require(reuse.get("verified") is True and reuse.get("current_run")==current,"Prior provenance not verified for this run")
    prior,new,product,failed,output=(getattr(a,n).resolve() for n in ("prior","new","product","failed","output"))
    require(all(q!=output and q not in output.parents and output not in q.parents for q in (prior,new,product,failed)),"Separate evidence destination required")
    require(not output.exists() or not any(output.iterdir()),"Evidence destination must start empty");output.mkdir(parents=True,exist_ok=True)
    files=[];warnings=[];expected={x["path"]:x for x in reuse["validated_files"]};jar=reuse["jar"]
    for path,relative in safe_files(prior):
        pin=expected.get(relative.as_posix(),{});require(digest(path)==pin.get("sha256") and path.stat().st_size==pin.get("bytes"),"Original file changed")
        files.append(copy(path,relative,"recovered",output,"unchanged-original-evidence"))
    require(len(files)==len(expected)==374,"Original consolidated batch incomplete")
    failed_expected={x["path"]:x for x in reuse["failed_native_input_files"]};failed_count=0
    for path,relative in safe_files(failed):
        pin=failed_expected.get(relative.as_posix(),{});require(digest(path)==pin.get("sha256") and path.stat().st_size==pin.get("bytes"),"Diagnosed original changed")
        files.append(copy(path,relative,"failed-native-motion",output,"unchanged-failed-attempt"));failed_count+=1
    require(failed_count==len(failed_expected)==18,"Diagnosed attempt is incomplete")
    files.append(copy(ROOT/"build/ui-hover-reuse.json",Path("ui-hover-reuse.json"),"provenance",output,"reuse-validation"))
    require(digest(product/jar["filename"])==jar["sha256"] and (product/jar["filename"]).stat().st_size==jar["bytes"],"The original candidate archive differs")
    original=read(prior/"index.json")
    for path,relative in safe_files(new):
        if any(x.startswith(".") or x.lower() in BLOCKED for x in relative.parts):continue
        category=kind(relative)
        if relative.parts[:1]==("screenshots",) and relative.name in CAPTURES:category="original-in-game-screenshot"
        if relative.name=="ui-launches.json" or relative.name.startswith("native-pointer-") and relative.suffix in (".json",".log"):category="result"
        if category:files.append(copy(path,relative,"compact-hover",output,category))
    def report(name,required=True):
        path=output/"compact-hover"/name
        if path.is_file():return read(path)
        if required:warnings.append("Missing "+name+"; no pass inferred")
        return {}
    client,server,launch,progress=report("client-results.json"),report("server-results.json"),report("launch-result.json"),report("client-progress.json",False)
    native_status,native_result=report("native-pointer-status.json"),report("native-pointer-result.json")
    if not(native_status.get("ready") is True and native_status.get("input")==native_result.get("input")=="jdk21_robot_native_queue" and native_status.get("java_runtime")=="21.0.13.1+2-LTS" and native_status.get("run_id")==current["run_id"] and native_status.get("commit")==current["commit"] and native_result.get("sequence")==2 and native_result.get("game_state_setters") is False):warnings.append("Native OS pointer delivery not independently recorded")
    identities={}
    for side,value,checks in (("client",client,CLIENT),("server",server,SERVER)):
        if not(value.get("passed") is True and value.get("scenario")=="compact_scroll_unhovered" and value.get("product_sha256")==jar["sha256"] and all(value.get(k)==v for k,v in current.items())):warnings.append(side+": incomplete or incorrect provenance: "+str(value.get("error","no final result")))
        identity=value.get("runtime_identity") or {};mods=identity.get("loaded_mods") or {};archive=identity.get("packaged_jar",{})
        valid=identity.get("verified") is True and identity.get("java",{}).get("matches_deployed_runtime") is True
        valid=valid and all(mods.get(k,{}).get("version")==v for k,v in {**MODS,"raidkeeper":"0.1.0-beta.3"}.items()) and all(mods.get(k,{}).get("sha256")==v for k,v in HASHES.items())
        valid=valid and all(archive.get(k)==v for k,v in jar.items()) and all(archive.get(k) is True for k in ("origin_matches_expected","resources_verified","tests_excluded"))
        identities[side]={"validated":bool(valid),"runtime_identity":identity}
        if not valid:warnings.append(side+": exact packaged runtime not verified")
        if {c.get("check") for c in value.get("checks",[]) if c.get("status")=="passed"}!=checks:warnings.append(side+": unexpected check set")
    if not(launch.get("passed") is True and launch.get("scenario")=="compact_scroll_unhovered" and launch.get("client_exit_code")==launch.get("server_exit_code")==0 and launch.get("product_sha256")==jar["sha256"] and launch.get("run_id")==current["run_id"] and launch.get("commit")==current["commit"]):warnings.append("Native launcher did not establish both clean exits")
    settings=client.get("settings",{});visual=settings.get("compact_visual",{});observation=visual.get("observation",{})
    if not(settings.get("passed") is True and settings.get("base_background_calls")==0 and len(settings.get("received_production_payloads",[]))==1 and visual.get("passed") is True and observation.get("native_scroll_inputs")==7 and observation.get("tier7_visible") is True and observation.get("footer_accessible") is True and observation.get("renderer_overrides") is False and observation.get("native_pointer_moves")==2 and observation.get("native_input_delivery")=="jdk21_robot_native_queue" and observation.get("clear_frames",0)>=12 and observation.get("clear_for_ms",0)>=750 and clear_hover(observation.get("hover",{}))):warnings.append("Native effective hover clearing incomplete")
    trace=visual.get("hover_trace",[])
    if [x.get("stage") for x in trace]!=["before_native_motion","after_first_native_motion","stable_effective_hover_clear"] or not clear_hover(trace[-1] if trace else {}):warnings.append("Native hover transition trace incomplete")
    if not(client.get("command_inputs")==1 and client.get("fixture_setup_commands")==2 and client.get("settings_widget_inputs")==1 and server.get("marks")=={} and server.get("denied_permission_checks")==0):warnings.append("Additional previously completed interaction cases may have executed")
    captures=[];seen=set()
    for capture in (client if client.get("scenarios") else progress).get("scenarios",[]):
        name=capture.get("screenshot");relative=f"compact-hover/screenshots/{name}";matches=[x for x in files if x["path"]==relative and x["kind"]=="original-in-game-screenshot"]
        valid=name in CAPTURES and name not in seen and len(matches)==1 and all(matches[0][k]==capture.get(k) for k in ("bytes","sha256")) and all(capture.get(k)==v for k,v in current.items()) and capture.get("scenario")=="compact_scroll_unhovered" and capture.get("product_sha256")==jar["sha256"] and capture.get("client_connected") is True
        valid=valid and tuple(capture.get(k) for k in ("framebuffer_width","framebuffer_height","gui_scale"))==(960,720,3.0) and capture.get("ui",{}).get("base_background_calls")==0
        if valid:seen.add(name)
        else:warnings.append("Original capture/provenance invalid: "+str(name))
        captures.append({**capture,"path":relative if matches else None,"original_file_validated":bool(valid),"tested_jar":jar})
    if seen!=CAPTURES:warnings.append("Missing original focused captures")
    comparison={}
    if seen==CAPTURES:
        try:
            capture=next(c for c in captures if c["screenshot"]=="ui-11-compact-hover-cleared-scrolled.png")
            require(capture["ui"].get("screen_present") is True and capture["ui"].get("left")==48 and capture["ui"].get("right")==272,"Expected original compact panel absent")
            require(clear_hover(capture["ui"].get("hover",{})),"Original screenshot was not guarded by effective native hover")
            comparison={"passed":True,"reference":"compact-hover/screenshots/ui-10-compact-hover-world.png","screenshot":capture["path"],"bands":margins(png_rgb(output/"compact-hover/screenshots/ui-10-compact-hover-world.png"),png_rgb(output/capture["path"]),capture),"unchanged_analysis":"Uses the original PNG decoder, exposed-strip geometry and >=98% within 3 RGB threshold unchanged; no pixel masks, image edits or relaxed threshold."}
        except Exception as error:warnings.append("Focused exposed-world comparison: "+str(error))
    conclusion=os.environ.get("KEEPER_COMPACT_JOB_CONCLUSION","unknown")
    if conclusion!="success":warnings.append("Focused client job concluded "+conclusion)
    resolved=not warnings
    limits=[
        "Same exact beta.3 JAR built in run 46940652663 at commit 43397b5e61bb79fec4aad804d716f1c065d1527d, 104857 bytes. No product rebuild or duplicate JAR delivery; only the disposable fixture is compiled.",
        "Only the unresolved compact scrolled case executes: 960x720, GUI scale 3, native /raidkeeper, wheel/Page Down and two distinct native OS pointer movements from the exact JDK into the empty top-left strip. Native mouse-handler/effective GUI coordinates must match real render arguments at (12,8), with no hovered/hit widget or tooltip request/draw for at least 12 frames and 750 ms. Capture is independently guarded again immediately before Screenshot.grab.",
        "The observers only read state. No mouse-handler or widget fields, focus, tooltip state, renderer arguments or callbacks are overridden; no event is cancelled. Screenshots remain original native bytes. The same original PNG decoder, strip geometry and >=98% within 3 RGB threshold are retained.",
        "The recovered 374-file batch is copied unchanged under recovered, and the 18 original files from the diagnosed GLFW input failure in run 46967773584 are preserved under failed-native-motion. Both earlier failed compact captures, their original assertions, logs and recovery explanation remain visible with their actual runs. No historical failure is relabeled as a pass; new evidence has this run's own provenance.",
        "Original normal/compact edit, Save/Reload/Close and ordinary-player denial results retain run 46940652663 provenance. Eight original world-margin comparisons are reused. Earlier gameplay retains its exact beta.2 JAR/run identity; 54 non-screen product entries are byte-identical in beta.3. No broader UI, headless or gameplay matrix is repeated.",
        "Client and server must still verify Minecraft 1.21.1, NeoForge 21.1.249, Temurin 21.0.13.1+2-LTS, Cobblemon 1.8.4+1.21.1, Raid Dens 0.14.2+1.21.1 and the approved official Carry On 2.2.6 archive. The active/private Unyielding preset and custom Carry On parity remain unverified; neither is imported or inferred.",
        "No reconnect/cleanup or other gameplay case executes in this focused continuation. Standard free hosted Actions and disposable loopback fixture only. No TEST/live/PC changes, installation, paid runner, new private input, merge or release. Worlds, real player data, secrets and upstream asset archives are excluded.",
    ]
    index={"schema_version":14,"artifact_name":ARTIFACT,"generated_at_utc":datetime.now(timezone.utc).isoformat(),"current_run":current,"ui_complete":resolved,"compact_visual_complete":resolved,"compact_job_conclusion":conclusion,"jar":jar,"diagnosed_native_input_failure":{"source":reuse["source"]["native_motion_failure"],"files_preserved":18,"unchanged":True},"prior_recovery":{"source":reuse["source"],"files_preserved":374,"unchanged":True,"source_index":"recovered/index.json","source_evidence":"recovered/EVIDENCE.md","original_passed_world_comparisons":8},"compact_hover":{"identities":identities,"client_report":client,"server_report":server,"launch_report":launch,"native_pointer_status":native_status,"native_pointer_result":native_result,"screenshots":captures,"outside_world_comparison":comparison},"limitations":limits,"warnings":warnings,"files":files}
    (output/"index.json").write_text(json.dumps(index,indent=2)+"\n")
    lines=["# Keeper compact native hover evidence","",f"Actual focused client/server run: {current['run_url']}","",f"Fixture commit: `{current['commit']}`. Complete: **{resolved}**.","",f"Exact existing candidate: `{jar['filename']}`, {jar['bytes']} bytes, SHA-256 `{jar['sha256']}`.","","## Original rendered evidence","","[Recovered evidence and all prior original failures/successes](recovered/EVIDENCE.md) remain unchanged. No passing case is rerun.","","| View | Actual run | Original capture |","| --- | --- | --- |","| Normal connected settings, reused | 46940652663 | [Normal](recovered/source-46947390411/original-ui/ui-client/screenshots/ui-02-normal-settings.png) |","| Compact connected settings, reused | 46940652663 | [Compact](recovered/source-46947390411/original-ui/ui-client/screenshots/ui-02-compact-settings.png) |","| Earlier unresolved compact tooltip | 46947390411 | [Original failure](recovered/source-46947390411/compact-visual/screenshots/ui-09-compact-clear-scrolled.png) |"]
    for c in captures:lines.append(f"| {c['screenshot']} | {current['run_id']} | [Original]({c.get('path','')}) |")
    lines += ["","## Scope and limitations",""]+["- "+s for s in limits]
    if warnings:lines += ["","## Remaining gaps",""]+["- "+s for s in warnings]
    lines += ["","The exact runtime identities, effective hover transition trace, screenshot-time guard and both-side pixel results are in index.json. SHA256SUMS covers every bundled file except itself. Headless results have logs/results and no screenshot; separate visual demos keep their actual original scope.",""]
    (output/"EVIDENCE.md").write_text("\n".join(lines));(output/"SHA256SUMS").write_text("\n".join(sorted(f"{digest(p)}  {r.as_posix()}" for p,r in safe_files(output)))+"\n")
    print(json.dumps({"ui_complete":resolved,"prior_files_preserved":374,"new_original_screenshots":len(captures),"effective_hover":observation.get("hover",{}),"focused_world_comparison":comparison,"warnings":warnings},indent=2))
    if conclusion=="success":require(resolved,"Focused runtime succeeded but evidence gates remain unresolved")

if __name__=="__main__":main()
