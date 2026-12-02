"""Reuse the completed manual subcases of a failed later adventure, honestly scoped."""
from __future__ import annotations
import argparse
import json
import os
from pathlib import Path
from live_evidence_plan import ROOT, api, inventory, read_json, require, sha256
from collect_adventure_evidence import MANUAL, MANUAL_PNG, MODS

HASHES={"cobblemon":"89306baca7b4332fc4dcc448507b45ca0133254c70f77990a63c500ed9a7b863","cobblemonraiddens":"d3926cfcd26af4a35fd1382fe0bb48de915dba87a84741c9ebe2e593a730616b","carryon":"d4f9576b6593db9486a89d35c1d84c31ee89141d99dbae2aa470350ab53c4e09"}

def main():
    parser=argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--manual",type=Path,required=True)
    args=parser.parse_args()
    require(os.environ.get("GITHUB_ACTIONS")=="true" and os.environ.get("RUNNER_ENVIRONMENT")=="github-hosted","Reuse verification is hosted-only")
    pins=read_json(ROOT/"ci/native-manual-evidence-source.json")
    prior=read_json(ROOT/"build/adventure-prior-reuse.json")
    require(prior.get("verified") is True and os.environ["GITHUB_REPOSITORY"]==pins["repository"],"Verified unchanged product and prior greens required")
    run=api(pins,f"runs/{pins['run_id']}")
    require(run.get("head_sha")==pins["commit"] and run.get("status")=="completed" and run.get("conclusion")=="failure","Original partial run identity differs")
    jobs=api(pins,f"runs/{pins['run_id']}/jobs?filter=latest&per_page=100").get("jobs",[])
    job=next((j for j in jobs if j.get("name")=="adventure-client"),{})
    steps={s.get("name"):s.get("conclusion") for s in job.get("steps",[])}
    require(job.get("conclusion")=="failure" and steps.get("Observe native manual controls without Keeper on either side")=="success"
            and steps.get("Observe native parity and the no-addon adventure on the packaged Keeper server")=="failure","Original mode outcomes differ")
    artifact=api(pins,f"artifacts/{pins['artifact']['id']}")
    require(all(str(artifact.get(k))==str(v) for k,v in pins["artifact"].items() if k!="digest")
            and artifact.get("digest")==pins["artifact"]["digest"] and artifact.get("expired") is False
            and str(artifact.get("workflow_run",{}).get("id"))==pins["run_id"]
            and artifact.get("workflow_run",{}).get("head_sha")==pins["commit"],"Original raw artifact differs")
    folder=args.manual.resolve();actual=inventory(folder);expected={f["path"]:f for f in pins["files"]}
    require(len(expected)==len(pins["files"]) and set(actual)==set(expected),"Original file set differs")
    for name,path in actual.items():
        require(path.stat().st_size==expected[name]["bytes"] and sha256(path)==expected[name]["sha256"],f"Original bytes differ: {name}")
    origin={k:pins[k] for k in ("repository","run_id","run_url","commit")}
    baseline=read_json(folder/"baseline/server-results.json")
    candidate=read_json(folder/"candidate/server-state.json")
    require(baseline.get("passed") is True and all(baseline.get(k)==v and candidate.get(k)==v for k,v in origin.items()),"Wrong manual observations origin")
    manual=baseline.get("manual_parity",{})
    require(set(manual)==MANUAL and manual==candidate.get("marks"),"Seven actual native manual states do not match")
    for name,value in manual.items():
        require(all(value.get(k) is True for k in ("present","uuid_preserved","generation_disabled","ordinary_breaking_disabled")) and value.get("den_count")==1,"Native identity/controls/count parity failed")
        require(value.get("operator")== (not name.startswith("denied_")),"Wrong real permission state")
    require(manual["denied_reset"].get("active") is False and manual["denied_reset"].get("clears")==3
            and all(manual[n].get("active") is True and manual[n].get("clears")==0 for n in MANUAL-{"denied_reset"}),"Native reset/denial observations differ")
    scenarios=[]
    for mode in ("baseline","candidate"):
        client=read_json(folder/mode/"client-results.json")
        launch=read_json(folder/mode/"launch-result.json")
        require(all(client.get(k)==v for k,v in origin.items()) and client.get("mode")==mode and client.get("server_connected") is True and client.get("integrated_server") is False,"Wrong actual client origin")
        require(any(v.get("check")=="native_manual_controls" and v.get("status")=="passed" for v in client.get("checks",[])),"Manual client stage was not completed")
        require(sum(m.get("command_denial") is True for m in client.get("received_system_messages",[]))==2,"Both ordinary native command denials required")
        commands=client.get("native_chat_commands",[])
        require(commands[:6]==["crd dens 8 200 8 boss cobblemonraiddens:magikarp NONE false","crd dens 8 200 8 boss cobblemonraiddens:aerodactyl NONE false","crd dens 8 200 8 boss cobblemonraiddens:magikarp NONE false","crd resetclears 8 200 8","crd dens 8 200 8 boss cobblemonraiddens:aerodactyl NONE false","crd resetclears 8 200 8"],"Actual ChatScreen command sequence differs")
        if mode=="baseline":
            require(client.get("passed") is True and launch.get("passed") is True and launch.get("client_exit_code")==0 and launch.get("server_exit_code")==0,"Baseline was not complete")
            server_identity=baseline.get("runtime_identity",{})
        else:
            require(client.get("passed") is False and client.get("manual_phase")==25 and client.get("phase")==3 and "Bounded native adventure lifecycle timed out" in client.get("error","") and launch.get("passed") is False,"Partial candidate failure scope differs")
            server_identity=read_json(folder/"candidate/diagnostics/server/runtime-identity-adventure-server.json")
            require(all(server_identity.get("packaged_jar",{}).get(k)==v for k,v in prior["jar"].items()),"Partial candidate did not run the exact JAR")
        for side,identity in (("server",server_identity),("client",client.get("runtime_identity",{}))):
            mods=identity.get("loaded_mods",{})
            require(identity.get("verified") is True and identity.get("java",{}).get("matches_deployed_runtime") is True
                    and all(mods.get(k,{}).get("version")==v for k,v in MODS.items()) and all(mods.get(k,{}).get("sha256")==v for k,v in HASHES.items()),"Original exact runtime identity differs")
            if side=="client" or mode=="baseline":require("raidkeeper" not in mods,"Keeper present where absence is required")
            if side=="client":require(identity.get("keeper_absent") is True and len(identity.get("absent_resources",{}))==5 and all(identity["absent_resources"].values()),"Original client absence not established")
        captures=[s for s in client.get("scenarios",[]) if s.get("screenshot") in MANUAL_PNG]
        require(len(captures)==5 and {s["screenshot"] for s in captures}==MANUAL_PNG,"Original manual captures incomplete")
        for s in captures:
            name=f"{mode}/screenshots/{s['screenshot']}";file=expected.get(name,{})
            require(all(s.get(k)==v for k,v in origin.items()) and s.get("mode")==mode and s.get("client_product_present") is False
                    and s.get("server_product_present")== (mode=="candidate") and s.get("client_connected") is True
                    and all(s.get(k)==file.get(k) for k in ("bytes","sha256")),"Original screenshot bytes/provenance differ")
            scenarios.append({**s,"source_path":name,"reused":True,"original_file_validated":True})
    result={"verified":True,"original_files_unchanged":True,"current_run":prior["current_run"],"source":pins,
            "manual_parity_equal":True,"manual_cases":manual,"screenshots":scenarios,"validated_files":pins["files"],
            "scope":pins["scope"],"original_baseline_passed":True,"original_candidate_adventure_passed":False,
            "execution":"No completed manual case, baseline game or earlier green scenario is rerun. Only the incomplete adventure is continued in a fresh owned fixture."}
    path=ROOT/"build/native-manual-reuse.json";path.write_text(json.dumps(result,indent=2)+"\n")
    print(json.dumps({"verified":True,"manual_cases":len(manual),"original_captures":len(scenarios),"source_run":pins["run_url"],"candidate_adventure_originally_failed":True},indent=2))

if __name__=="__main__":main()
