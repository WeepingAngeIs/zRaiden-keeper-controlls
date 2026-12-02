"""Preserve the completed UI run and add only the missing unhovered compact view."""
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
CAPTURES={"ui-08-compact-clear-world.png","ui-09-compact-clear-scrolled.png"}
CLIENT={"real_rendered_client_join","compact_scroll_unhovered","compact_scroll_completed","server_independent_completion"}
SERVER={"exact_packaged_runtime","real_connected_landmark_fixture","visual_config_unchanged"}

def main():
    p=argparse.ArgumentParser(description=__doc__)
    for name in ("prior","new","product","output"):p.add_argument("--"+name,type=Path,required=True)
    a=p.parse_args();require(os.environ.get("GITHUB_ACTIONS")=="true" and os.environ.get("RUNNER_ENVIRONMENT")=="github-hosted","Hosted evidence only")
    current={"repository":os.environ["GITHUB_REPOSITORY"],"run_id":os.environ["GITHUB_RUN_ID"],"commit":os.environ["GITHUB_SHA"]};current["run_url"]=f"https://github.com/{current['repository']}/actions/runs/{current['run_id']}"
    reuse=read(ROOT/"build/ui-compact-reuse.json");require(reuse.get("verified") is True and reuse.get("current_run")==current,"Prior provenance not verified for this run")
    prior,new,product,output=(getattr(a,n).resolve() for n in ("prior","new","product","output"))
    require(all(q!=output and q not in output.parents and output not in q.parents for q in (prior,new,product)),"Separate evidence destination required")
    require(not output.exists() or not any(output.iterdir()),"Evidence destination must start empty");output.mkdir(parents=True,exist_ok=True)
    files=[];warnings=[];expected={x["path"]:x for x in reuse["validated_files"]};jar=reuse["jar"]
    for path,relative in safe_files(prior):
        pin=expected.get(relative.as_posix(),{});require(digest(path)==pin.get("sha256") and path.stat().st_size==pin.get("bytes"),"Original file changed")
        files.append(copy(path,relative,"original-ui",output,"unchanged-original-evidence"))
    require(len(files)==len(expected)==327,"Original consolidated batch incomplete")
    files.append(copy(ROOT/"build/ui-compact-reuse.json",Path("ui-compact-reuse.json"),"provenance",output,"reuse-validation"))
    require(digest(product/jar["filename"])==jar["sha256"] and (product/jar["filename"]).stat().st_size==jar["bytes"],"The original candidate archive differs")
    original=read(prior/"index.json")
    for path,relative in safe_files(new):
        if any(x.startswith(".") or x.lower() in BLOCKED for x in relative.parts):continue
        category=kind(relative)
        if relative.parts[:1]==("screenshots",) and relative.name in CAPTURES:category="original-in-game-screenshot"
        if relative.name=="ui-launches.json":category="result"
        if category:files.append(copy(path,relative,"compact-visual",output,category))
    def report(name,required=True):
        path=output/"compact-visual"/name
        if path.is_file():return read(path)
        if required:warnings.append("Missing "+name+"; no pass inferred")
        return {}
    client,server,launch,progress=report("client-results.json"),report("server-results.json"),report("launch-result.json"),report("client-progress.json",False)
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
    if not(settings.get("passed") is True and settings.get("base_background_calls")==0 and len(settings.get("received_production_payloads",[]))==1 and visual.get("passed") is True and observation.get("native_scroll_inputs")==7 and observation.get("tier7_visible") is True and observation.get("footer_accessible") is True and observation.get("renderer_overrides") is False and 0<=observation.get("pointer_x",-1)<10 and 0<=observation.get("pointer_y",-1)<10):warnings.append("Native unhovered scrolling observation incomplete")
    if not(client.get("command_inputs")==1 and client.get("fixture_setup_commands")==2 and client.get("settings_widget_inputs")==1 and server.get("marks")=={} and server.get("denied_permission_checks")==0):warnings.append("Additional previously completed interaction cases may have executed")
    captures=[];seen=set()
    for capture in (client if client.get("scenarios") else progress).get("scenarios",[]):
        name=capture.get("screenshot");relative=f"compact-visual/screenshots/{name}";matches=[x for x in files if x["path"]==relative and x["kind"]=="original-in-game-screenshot"]
        valid=name in CAPTURES and name not in seen and len(matches)==1 and all(matches[0][k]==capture.get(k) for k in ("bytes","sha256")) and all(capture.get(k)==v for k,v in current.items()) and capture.get("scenario")=="compact_scroll_unhovered" and capture.get("product_sha256")==jar["sha256"] and capture.get("client_connected") is True
        valid=valid and tuple(capture.get(k) for k in ("framebuffer_width","framebuffer_height","gui_scale"))==(960,720,3.0) and capture.get("ui",{}).get("base_background_calls")==0
        if valid:seen.add(name)
        else:warnings.append("Original capture/provenance invalid: "+str(name))
        captures.append({**capture,"path":relative if matches else None,"original_file_validated":bool(valid),"tested_jar":jar})
    if seen!=CAPTURES:warnings.append("Missing original focused captures")
    comparison={}
    if seen==CAPTURES:
        try:
            capture=next(c for c in captures if c["screenshot"]=="ui-09-compact-clear-scrolled.png")
            require(capture["ui"].get("screen_present") is True and capture["ui"].get("left")==48 and capture["ui"].get("right")==272,"Expected original compact panel absent")
            comparison={"passed":True,"reference":"compact-visual/screenshots/ui-08-compact-clear-world.png","screenshot":capture["path"],"bands":margins(png_rgb(output/"compact-visual/screenshots/ui-08-compact-clear-world.png"),png_rgb(output/capture["path"]),capture),"unchanged_analysis":"Uses the original PNG decoder, exposed-strip geometry and >=98% within 3 RGB threshold unchanged; no pixel masks, image edits or relaxed threshold."}
        except Exception as error:warnings.append("Focused exposed-world comparison: "+str(error))
    conclusion=os.environ.get("KEEPER_COMPACT_JOB_CONCLUSION","unknown")
    if conclusion!="success":warnings.append("Focused client job concluded "+conclusion)
    resolved=not warnings
    limits=[
        "Product candidate is the original beta.3 archive built and tested in run 46940652663 at commit 43397b5e61bb79fec4aad804d716f1c065d1527d. It is reused byte-for-byte; this follow-up compiles only fixture code and does not rebuild or publish another product JAR.",
        "Original UI run: real client/server success with 12 client checks, 9 server checks and 13 unedited captures. Normal 1280x720 GUI scale 2 and compact 960x720 scale 3 Save/Reload/Close, scrolling and compact ordinary-player denial remain attributed to that actual run. Eight original exposed-world comparisons passed exactly.",
        "The original evidence job failed because a legitimate tier-help hover tooltip occupies part of the compact scrolled frame's left comparison strip. Its original screenshot, failed comparison, complete logs and index remain unchanged under original-ui. No retroactive pass is claimed for that broad strip in the hovered frame.",
        "This run adds only a fresh real connected compact scrolling view with the native pointer outside the panel and its own world-reference frame. The unchanged original comparison checks both exposed strips; no tooltip renderer is suppressed, no image is edited and the threshold is not relaxed. The new two captures keep this run's exact provenance.",
        "All 327 prior evidence files, including the 289-file earlier gameplay batch, remain byte-identical. Earlier gameplay tests retain beta.2 provenance. Fifty-four non-screen production archive entries are byte-identical between beta.2 and beta.3; the metadata version and screen class family are the only differences. Previously passing game scenarios are not rerun.",
        "Exact runtime remains Minecraft 1.21.1, NeoForge 21.1.249, Temurin 21.0.13.1+2-LTS, Cobblemon 1.8.4+1.21.1, Raid Dens 0.14.2+1.21.1 and the approved official Carry On 2.2.6 archive. No custom Carry On or current/private preset is imported or inferred. Current active pack settings remain unverified.",
        "Keeper's own menu is the settings screen. Upstream Raid Dens/Cobblemon adventure overlays and the visible starter notification remain unchanged. Disconnect/reconnect cleanup is not tested in this UI-fix batch. Only standard hosted Actions and disposable loopback fixtures; no TEST/live/PC changes, installation, merge, release or new public input. Worlds, real player data, secrets and upstream asset archives are excluded.",
    ]
    index={"schema_version":12,"artifact_name":ARTIFACT,"generated_at_utc":datetime.now(timezone.utc).isoformat(),"current_run":current,"ui_complete":resolved,"compact_visual_complete":resolved,"compact_job_conclusion":conclusion,"jar":jar,"original_ui":{"source":reuse["source"],"files_preserved":327,"unchanged":True,"runtime_passed":True,"evidence_job_conclusion":"failure","analysis_gap":reuse["source"]["known_analysis_gap"],"source_index":"original-ui/index.json","source_evidence":"original-ui/EVIDENCE.md","original_checks":{"client":12,"server":9},"original_captures":13,"original_passed_world_comparisons":8},"compact_visual":{"identities":identities,"client_report":client,"server_report":server,"launch_report":launch,"screenshots":captures,"outside_world_comparison":comparison},"limitations":limits,"warnings":warnings,"files":files}
    (output/"index.json").write_text(json.dumps(index,indent=2)+"\n")
    lines=["# Keeper world-visible UI evidence","",f"Focused visual follow-up: {current['run_url']}","",f"Follow-up commit: `{current['commit']}`. Complete: **{resolved}**.","",f"Exact original candidate: `{jar['filename']}`, {jar['bytes']} bytes, SHA-256 `{jar['sha256']}`.","","## Original rendered evidence","","[Original two-scale runtime and all previous evidence](original-ui/EVIDENCE.md) remains unchanged, including the original tooltip comparison failure.","","| View | Actual run | Original capture |","| --- | --- | --- |","| Normal connected settings | 46940652663 | [Normal](original-ui/ui-client/screenshots/ui-02-normal-settings.png) |","| Compact connected settings | 46940652663 | [Compact](original-ui/ui-client/screenshots/ui-02-compact-settings.png) |","| Compact permission denial | 46940652663 | [Denied](original-ui/ui-client/screenshots/ui-07-compact-denied.png) |","| Original compact scrolled hover tooltip | 46940652663 | [Hovered](original-ui/ui-client/screenshots/ui-03-compact-scrolled.png) |"]
    for c in captures:lines.append(f"| {c['screenshot']} | {current['run_id']} | [Original]({c.get('path','')}) |")
    lines += ["","## Scope and limitations",""]+["- "+s for s in limits]
    if warnings:lines += ["","## Remaining gaps",""]+["- "+s for s in warnings]
    lines += ["","Original screenshot bytes are unmodified. Exact runtime identities, original job outcomes, reuse validation and both-side pixel results are in index.json. SHA256SUMS covers every bundled file except itself.",""]
    (output/"EVIDENCE.md").write_text("\n".join(lines));(output/"SHA256SUMS").write_text("\n".join(sorted(f"{digest(p)}  {r.as_posix()}" for p,r in safe_files(output)))+"\n")
    print(json.dumps({"ui_complete":resolved,"original_files_preserved":327,"new_original_screenshots":len(captures),"focused_world_comparison":comparison,"warnings":warnings},indent=2))
    if conclusion=="success":require(resolved,"Focused runtime succeeded but evidence gates remain unresolved")

if __name__=="__main__":main()
