"""Verify successful native runtime originals before evidence-only consolidation."""
from __future__ import annotations
import argparse
import json
import os
from pathlib import Path
from live_evidence_plan import ROOT, api, git, inventory, read_json, require, sha256

def main():
    parser=argparse.ArgumentParser(description=__doc__);parser.add_argument("--adventure",type=Path,required=True);args=parser.parse_args()
    require(os.environ.get("GITHUB_ACTIONS")=="true" and os.environ.get("RUNNER_ENVIRONMENT")=="github-hosted","Hosted evidence-only verification required")
    pins=read_json(ROOT/"ci/completed-adventure-evidence-source.json");prior=read_json(ROOT/"build/adventure-prior-reuse.json")
    require(prior.get("verified") is True and pins["repository"]==os.environ["GITHUB_REPOSITORY"],"Unchanged original product must already be verified")
    require(not git("diff","--name-only",pins["commit"],"HEAD","--","build.gradle","src/adventurecommon","src/adventureclient","src/adventureserver","src/adventurebaseline","ci/adventure_fixture.py").strip(),"Successful native fixture source changed")
    run=api(pins,f"runs/{pins['run_id']}")
    require(run.get("head_sha")==pins["commit"] and run.get("status")=="completed" and run.get("conclusion")=="success","Native runtime run is not green")
    jobs=api(pins,f"runs/{pins['run_id']}/jobs?filter=latest&per_page=100").get("jobs",[])
    require({j.get("name") for j in jobs}=={"adventure-client","evidence-batch"} and all(j.get("conclusion")=="success" for j in jobs),"Original hosted job results differ")
    artifact=api(pins,f"artifacts/{pins['artifact']['id']}")
    require(all(str(artifact.get(k))==str(v) for k,v in pins["artifact"].items()) and artifact.get("expired") is False
            and str(artifact.get("workflow_run",{}).get("id"))==pins["run_id"] and artifact.get("workflow_run",{}).get("head_sha")==pins["commit"],"Native original artifact identity changed")
    folder=args.adventure.resolve();actual=inventory(folder);expected={f["path"]:f for f in pins["files"]}
    require(len(expected)==len(pins["files"]) and set(actual)==set(expected),"Native original file inventory differs")
    for name,path in actual.items():require(path.stat().st_size==expected[name]["bytes"] and sha256(path)==expected[name]["sha256"],f"Native original bytes differ: {name}")
    for name in ("server-results.json","client-results.json","launch-result.json"):
        result=read_json(folder/"candidate"/name)
        require(result.get("passed") is True and result.get("run_id")==pins["run_id"] and result.get("commit")==pins["commit"],"Original runtime did not pass")
        if name=="launch-result.json":require(result.get("server_exit_code")==0 and result.get("client_exit_code")==0,"Original JVM exits were not clean")
    result={"verified":True,"original_files_unchanged":True,"current_run":prior["current_run"],"source":pins,"validated_files":pins["files"],
            "native_job_conclusion":"success","prior_jobs":[{"name":j["name"],"id":str(j["id"]),"conclusion":j["conclusion"]} for j in jobs],
            "execution":"Evidence processing only. No Minecraft, Gradle, Java, product build or completed test executes again."}
    (ROOT/"build/adventure-completed-reuse.json").write_text(json.dumps(result,indent=2)+"\n")
    print(json.dumps({"verified":True,"original_files":len(expected),"native_run":pins["run_url"],"runtime_executed_again":False},indent=2))

if __name__=="__main__":main()
