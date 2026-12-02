"""Preserve prior originals and certify only the new world-visible packaged UI."""
import argparse
from datetime import datetime, timezone
import json
import os
from pathlib import Path
import struct
import zlib
from collect_live_evidence import BLOCKED, copy, digest, read, require, safe_files
from collect_adventure_evidence import ARTIFACT, MODS, kind
from collect_adventure_continuation import HASHES

ROOT=Path(__file__).resolve().parents[1]
CAPTURES={f"ui-{n}-{mode}-{suffix}.png" for mode in ("normal","compact") for n,suffix in (("01","world"),("02","settings"),("03","scrolled"),("04","saved"),("05","reloaded"),("06","closed"))}|{"ui-07-compact-denied.png"}
CLIENT_CHECKS={"real_rendered_client_join","settings_sequence_completed","server_independent_completion","compact_permission_feedback"}|{f"{m}_{c}" for m in ("normal","compact") for c in ("world_visibility","native_scroll","save_reload","close_world")}
SERVER_CHECKS={"exact_packaged_runtime","real_connected_landmark_fixture","compact_permission_guard"}|{f"{m}_{c}" for m in ("normal","compact") for c in ("save_persisted","reload_preserved","closed_preserved")}

def png_rgb(path):
    """Read original native RGB/RGBA PNG bytes for analysis, never rewrite them."""
    data=path.read_bytes();require(data[:8]==b"\x89PNG\r\n\x1a\n","Invalid PNG")
    pos=8;compressed=[];header=None
    while pos<len(data):
        size=struct.unpack_from(">I",data,pos)[0];tag=data[pos+4:pos+8];body=data[pos+8:pos+8+size];pos+=size+12
        if tag==b"IHDR":header=struct.unpack(">IIBBBBB",body)
        elif tag==b"IDAT":compressed.append(body)
        elif tag==b"IEND":break
    require(header is not None,"Missing PNG header")
    width,height,depth,color,compression,filtering,interlace=header
    require(depth==8 and color in (2,6) and compression==filtering==interlace==0,"Unsupported native PNG encoding")
    bpp=4 if color==6 else 3;stride=width*bpp;raw=zlib.decompress(b"".join(compressed));require(len(raw)==height*(stride+1),"Invalid PNG rows")
    out=bytearray(width*height*3);prior=bytearray(stride);offset=0
    for y in range(height):
        f=raw[offset];row=bytearray(raw[offset+1:offset+1+stride]);offset+=stride+1
        require(0<=f<=4,"Invalid PNG filter")
        if f:
            for x in range(stride):
                a=row[x-bpp] if x>=bpp else 0;b=prior[x];c=prior[x-bpp] if x>=bpp else 0
                if f==1:v=a
                elif f==2:v=b
                elif f==3:v=(a+b)//2
                else:
                    p=a+b-c;pa,pb,pc=abs(p-a),abs(p-b),abs(p-c);v=a if pa<=pb and pa<=pc else b if pb<=pc else c
                row[x]=(row[x]+v)&255
        if bpp==3:out[y*width*3:(y+1)*width*3]=row
        else:
            for x in range(width):out[(y*width+x)*3:(y*width+x+1)*3]=row[x*4:x*4+3]
        prior=row
    return width,height,out

def margins(reference,current,viewport):
    w,h,ref=reference;cw,ch,actual=current;require((cw,ch)==(w,h),"Comparison viewport differs")
    scale=viewport["gui_scale"];panel=viewport["ui"]
    bands={"left":(4,int(panel["left"]*scale)-8),"right":(int(panel["right"]*scale)+8,w-4)}
    result={}
    for side,(x0,x1) in bands.items():
        require(x1-x0>=100,"Too little exposed original world")
        same=total=delta=0;colors=set()
        for y in range(int(h*.15),int(h*.60)):
            for x in range(x0,x1):
                k=(y*w+x)*3;a=ref[k:k+3];b=actual[k:k+3];d=max(abs(a[t]-b[t]) for t in range(3));same+=d<=3;total+=1;delta+=sum(abs(a[t]-b[t]) for t in range(3));colors.add(bytes(a))
        result[side]={"pixels":total,"fraction_matching_within_3_rgb":same/total,"mean_channel_difference":delta/(total*3),"reference_colors":len(colors),"exposed_width_pixels":x1-x0}
        require(same/total>=.98 and len(colors)>=4,"Exposed world differs from its original unoccluded reference: "+side+" "+str(result[side]))
    return result

def main():
    p=argparse.ArgumentParser(description=__doc__)
    for n in ("prior","new","product","output"):p.add_argument("--"+n,type=Path,required=True)
    a=p.parse_args();require(os.environ.get("GITHUB_ACTIONS")=="true","Hosted evidence only")
    current={"repository":os.environ["GITHUB_REPOSITORY"],"run_id":os.environ["GITHUB_RUN_ID"],"commit":os.environ["GITHUB_SHA"]};current["run_url"]=f"https://github.com/{current['repository']}/actions/runs/{current['run_id']}"
    reuse=read(ROOT/"build/ui-prior-reuse.json");require(reuse.get("verified") is True and reuse.get("current_run")==current,"Prior evidence was not verified for this run")
    prior,new,product,output=(getattr(a,n).resolve() for n in ("prior","new","product","output"))
    require(all(q!=output and q not in output.parents and output not in q.parents for q in (prior,new,product)),"Separate output required")
    require(not output.exists() or not any(output.iterdir()),"Output must start empty");output.mkdir(parents=True,exist_ok=True)
    files=[];warnings=[];expected={x["path"]:x for x in reuse["validated_files"]}
    for path,relative in safe_files(prior):
        pin=expected.get(relative.as_posix(),{});require(digest(path)==pin.get("sha256") and path.stat().st_size==pin.get("bytes"),"Prior bytes changed")
        files.append(copy(path,relative,"prior-green",output,"unchanged-original-evidence"))
    require(len(files)==len(expected)==289,"Incomplete prior canonical batch")
    files.append(copy(ROOT/"build/ui-prior-reuse.json",Path("ui-prior-reuse.json"),"provenance",output,"reuse-validation"))
    build={};jar={}
    if (product/"build-identity.json").is_file():
        build=read(product/"build-identity.json");jar=build.get("jar",{})
        files.append(copy(product/"build-identity.json",Path("build-identity.json"),"product",output,"artifact-byte-comparison"))
        target=product/jar.get("filename","missing")
        if not (build.get("verified") is True and build.get("gameplay_entries_unchanged") is True and build.get("metadata_version_only") is True and all(build.get(k)==v for k,v in current.items()) and target.is_file() and digest(target)==jar.get("sha256") and target.stat().st_size==jar.get("bytes")):
            warnings.append("New packaged archive identity or unchanged gameplay entry comparison failed")
    else:warnings.append("Missing new candidate build identity")
    for path,relative in safe_files(new):
        if any(x.startswith(".") or x.lower() in BLOCKED for x in relative.parts):continue
        category=kind(relative)
        if relative.parts[:1]==("screenshots",) and relative.name in CAPTURES:category="original-in-game-screenshot"
        if relative.name=="ui-launches.json":category="result"
        if category:files.append(copy(path,relative,"ui-client",output,category))
    def report(name,required=True):
        path=output/"ui-client"/name
        if path.is_file():return read(path)
        if required:warnings.append("Missing "+name+"; no pass inferred")
        return {}
    client,server,launch,progress=report("client-results.json"),report("server-results.json"),report("launch-result.json"),report("client-progress.json",False)
    identities={}
    for side,value,checks in (("client",client,CLIENT_CHECKS),("server",server,SERVER_CHECKS)):
        if not(value.get("passed") is True and value.get("scenario")=="world_visible_settings" and value.get("product_sha256")==jar.get("sha256") and all(value.get(k)==v for k,v in current.items())):warnings.append(side+": failed/incomplete or incorrect execution provenance: "+str(value.get("error","no final result")))
        identity=value.get("runtime_identity") or {};mods=identity.get("loaded_mods") or {};archive=identity.get("packaged_jar",{})
        valid=bool(jar) and identity.get("verified") is True and identity.get("java",{}).get("matches_deployed_runtime") is True
        valid=valid and all(mods.get(k,{}).get("version")==v for k,v in {**MODS,"raidkeeper":"0.1.0-beta.3"}.items()) and all(mods.get(k,{}).get("sha256")==v for k,v in HASHES.items())
        valid=valid and all(archive.get(k)==v for k,v in jar.items()) and all(archive.get(k) is True for k in ("origin_matches_expected","resources_verified","tests_excluded"))
        identities[side]={"validated":bool(valid),"runtime_identity":identity}
        if not valid:warnings.append(side+": exact packaged runtime not verified")
        actual={c.get("check") for c in value.get("checks",[]) if c.get("status")=="passed"}
        if actual!=checks:warnings.append(side+": unexpected check set; missing "+str(sorted(checks-actual)))
    if not(launch.get("passed") is True and launch.get("scenario")=="world_visible_settings" and launch.get("client_exit_code")==launch.get("server_exit_code")==0 and launch.get("product_sha256")==jar.get("sha256") and launch.get("commit")==current["commit"] and launch.get("run_id")==current["run_id"]):warnings.append("Native launcher did not establish both clean exits")
    settings=client.get("settings",{})
    if not(settings.get("passed") is True and settings.get("base_background_calls")==0 and settings.get("native_scroll_inputs",0)>12 and len(settings.get("layouts",[]))==9 and all(x.get("bounds_and_non_overlap") is True and x.get("base_background_calls")==0 for x in settings.get("layouts",[]))):warnings.append("New layout/native scroll/background observations incomplete")
    captures=[];seen=set()
    for capture in (client if client.get("scenarios") else progress).get("scenarios",[]):
        name=capture.get("screenshot");relative=f"ui-client/screenshots/{name}";matches=[x for x in files if x["path"]==relative and x["kind"]=="original-in-game-screenshot"]
        valid=name in CAPTURES and name not in seen and len(matches)==1 and all(matches[0][k]==capture.get(k) for k in ("bytes","sha256"))
        valid=valid and all(capture.get(k)==v for k,v in current.items()) and capture.get("scenario")=="world_visible_settings" and capture.get("product_sha256")==jar.get("sha256") and capture.get("client_connected") is True
        mode=capture.get("ui",{}).get("mode");size=(1280,720,2.0) if mode=="normal" else (960,720,3.0)
        valid=valid and tuple(capture.get(k) for k in ("framebuffer_width","framebuffer_height","gui_scale"))==size and capture.get("ui",{}).get("base_background_calls")==0
        if valid:seen.add(name)
        else:warnings.append("Original capture/provenance invalid: "+str(name))
        captures.append({**capture,"path":relative if matches else None,"original_file_validated":bool(valid),"tested_jar":jar})
    if seen!=CAPTURES:warnings.append("Missing original captures: "+str(sorted(CAPTURES-seen)))
    pixel_comparisons=[];references={}
    for capture in captures:
        if not(capture.get("original_file_validated") and capture.get("ui",{}).get("screen_present")):continue
        try:
            mode=capture["ui"]["mode"]
            if mode not in references:references[mode]=png_rgb(output/f"ui-client/screenshots/ui-01-{mode}-world.png")
            comparison=margins(references[mode],png_rgb(output/capture["path"]),capture)
            pixel_comparisons.append({"screenshot":capture["screenshot"],"reference":f"ui-01-{mode}-world.png","passed":True,"bands":comparison})
        except Exception as failure:warnings.append("Original exposed-world comparison: "+capture["screenshot"]+": "+str(failure))
    if len(pixel_comparisons)!=9:warnings.append("All nine original open-panel captures were not compared with unoccluded world references")
    conclusion=os.environ.get("KEEPER_UI_JOB_CONCLUSION","unknown")
    if conclusion!="success":warnings.append("UI job concluded "+conclusion)
    limits=[
        "New runtime coverage is the exact beta.3 packaged UI at 1280x720 GUI scale 2 and 960x720 scale 3, connected to a real dedicated server. No synthetic settings snapshots or direct server config setters. Native chat, click, text, wheel/Page Down, Save/Reload/Close and compact ordinary-player denial are observed.",
        "Original unedited PNG margins are compared with a same-size unoccluded world reference: left/right strips from 15% to 60% viewport height, excluding HUD/toasts and local panel. At least 98% of pixels must match within 3 RGB units per channel. A passive hook must record zero vanilla full-screen background calls; it never cancels rendering.",
        "Only KeeperSettingsScreen and product version changed. All other packaged entries must be byte-identical to beta.2 before launch. All 289 prior evidence files remain unchanged with their original beta.2 commit/JAR/run scope; those gameplay tests are not represented as newly executed beta.3 tests.",
        "The native adventure UI belongs to Raid Dens and is unchanged. Normal defeat and voluntary exit retain their earlier actual results. An uncovered disconnect/reconnect cleanup scenario is not executed in this UI-fix run.",
        "No current or archived Unyielding preset is imported or inferred. The fresh fixture explicitly disables natural generation and ordinary den breaking, uses the earlier disposable timer settings, and otherwise uses native defaults. Current active pack settings remain unverified.",
        "Minecraft 1.21.1, NeoForge 21.1.249, Temurin 21.0.13.1+2-LTS, Cobblemon 1.8.4+1.21.1, Raid Dens 0.14.2+1.21.1 and the approved official Carry On 2.2.6 archive are verified. Private custom Carry On is not imported or certified.",
        "Only standard free GitHub-hosted Actions and a disposable loopback fixture are used. Real player data, saved worlds, secrets and upstream asset archives are excluded. No TEST/live/PC changes, installation, merge, release or new public input. Earlier headless evidence has logs/results and no screenshot; earlier visual demos keep their actual provenance.",
    ]
    index={"schema_version":11,"artifact_name":ARTIFACT,"generated_at_utc":datetime.now(timezone.utc).isoformat(),"current_run":current,"ui_complete":not warnings,"ui_job_conclusion":conclusion,
           "jar":jar,"build_identity":build,"prior":{"source":reuse["source"],"files_preserved":289,"unchanged":True,"jar":reuse["jar"]},
           "ui":{"identities":identities,"client_report":client,"server_report":server,"launch_report":launch,"screenshots":captures,"outside_world_comparisons":pixel_comparisons},"limitations":limits,"warnings":warnings,"files":files}
    (output/"index.json").write_text(json.dumps(index,indent=2)+"\n")
    lines=["# Keeper world-visible administration UI","",f"Actual hosted build/runtime run: {current['run_url']}","",f"Commit: `{current['commit']}`. Complete: **{not warnings}**.","",f"Candidate: `{jar.get('filename','unavailable')}`, {jar.get('bytes','?')} bytes, SHA-256 `{jar.get('sha256','unverified')}`.","","## Original captures","","| Scenario | Original file | Verified |","| --- | --- | --- |"]
    for c in captures:lines.append(f"| {c.get('scope','').replace('|','/')} | [{c['screenshot']}]({c.get('path','')}) | {c['original_file_validated']} |")
    lines += ["","## Scope and reuse","","[Previous consolidated evidence](prior-green/EVIDENCE.md) is preserved with its original beta.2 provenance.",""]+["- "+s for s in limits]
    if warnings:lines += ["","## Unresolved checks",""]+["- "+s for s in warnings]
    lines += ["","The index contains exact runtime identities, native server observations, candidate byte comparisons and original PNG metrics. SHA256SUMS covers every bundled file except itself.",""]
    (output/"EVIDENCE.md").write_text("\n".join(lines));(output/"SHA256SUMS").write_text("\n".join(sorted(f"{digest(p)}  {r.as_posix()}" for p,r in safe_files(output)))+"\n")
    print(json.dumps({"ui_complete":not warnings,"screenshots":len(captures),"pixel_comparisons":len(pixel_comparisons),"preserved_files":289,"warnings":warnings},indent=2))
    if conclusion=="success":require(not warnings,"UI runtime succeeded but evidence gates remain unresolved")

if __name__=="__main__":main()
