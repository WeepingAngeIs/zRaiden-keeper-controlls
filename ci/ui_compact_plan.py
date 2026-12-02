"""Verify original UI successes and its precise visual gap without repeating them."""
import argparse
import json
import os
from pathlib import Path
from live_evidence_plan import ROOT, api, git, COMPARED_PATHS, inventory, read_json, require, runtime_dependencies, safe_relative, sha256

def main():
    p=argparse.ArgumentParser(description=__doc__)
    p.add_argument("--prior",type=Path,required=True);p.add_argument("--delivery",type=Path,required=True);a=p.parse_args()
    require(os.environ.get("GITHUB_ACTIONS")=="true" and os.environ.get("RUNNER_ENVIRONMENT")=="github-hosted","Standard hosted verification only")
    pins=read_json(ROOT/"ci/ui-compact-source.json");current={"repository":os.environ["GITHUB_REPOSITORY"],"run_id":os.environ["GITHUB_RUN_ID"],"commit":os.environ["GITHUB_SHA"]};current["run_url"]=f"https://github.com/{current['repository']}/actions/runs/{current['run_id']}"
    require(current["repository"]==pins["repository"],"Different repository")
    require(not git("diff","--name-only",pins["commit"],"HEAD","--",*COMPARED_PATHS).strip(),"Production changed after the actual UI runtime")
    require(not git("status","--porcelain","--",*COMPARED_PATHS,"build.gradle").strip(),"Dirty protected checkout")
    source=read_json(ROOT/"ci/live-evidence-source.json")
    require(runtime_dependencies(git("show",pins["commit"]+":build.gradle"),source)==runtime_dependencies(git("show","HEAD:build.gradle"),source),"Approved dependencies changed")
    run=api(pins,f"runs/{pins['run_id']}");require(run.get("head_sha")==pins["commit"] and run.get("status")=="completed" and run.get("conclusion")=="failure","Original run scope differs")
    jobs=api(pins,f"runs/{pins['run_id']}/jobs?filter=latest&per_page=100").get("jobs",[])
    require({j["name"]:j["conclusion"] for j in jobs}=={"ui-client":"success","evidence-batch":"failure"},"Original successful UI job or known analysis failure changed")
    for key in ("artifact","delivery_artifact"):
        pin=pins[key];artifact=api(pins,f"artifacts/{pin['id']}")
        require(str(artifact.get("id"))==pin["id"] and artifact.get("name")==pin["name"] and artifact.get("digest")==pin["digest"] and artifact.get("expired") is False and str(artifact.get("workflow_run",{}).get("id"))==pins["run_id"] and artifact.get("workflow_run",{}).get("head_sha")==pins["commit"],"Original artifact identity differs")
    prior=a.prior.resolve();require(sha256(prior/"index.json")==pins["index_sha256"] and sha256(prior/"SHA256SUMS")==pins["checksums_sha256"],"Original metadata changed")
    expected={}
    for line in (prior/"SHA256SUMS").read_text().splitlines():
        digest,name=line.split("  ",1);safe_relative(name);require(name not in expected and len(digest)==64,"Invalid original manifest");expected[name]=digest
    expected["SHA256SUMS"]=pins["checksums_sha256"];actual=inventory(prior)
    require(set(actual)==set(expected) and len(actual)==pins["file_count"],"Incomplete original evidence")
    validated=[]
    for name,path in sorted(actual.items()):
        require(sha256(path)==expected[name],"Original evidence bytes changed: "+name);validated.append({"path":name,"bytes":path.stat().st_size,"sha256":expected[name]})
    index=read_json(prior/"index.json");require(index.get("jar")==pins["jar"] and index.get("current_run",{}).get("commit")==pins["commit"] and index.get("current_run",{}).get("run_id")==pins["run_id"],"Original candidate provenance differs")
    require(index.get("ui_complete") is False and len(index.get("warnings",[]))==2 and index["warnings"][0].startswith("Original exposed-world comparison: ui-03-compact-scrolled.png:") and index["warnings"][1]=="All nine original open-panel captures were not compared with unoccluded world references","Unexpected previous failure; no pass inferred")
    ui=index["ui"];require(ui["client_report"].get("passed") is True and ui["server_report"].get("passed") is True and ui["launch_report"].get("passed") is True and len(ui["screenshots"])==13 and len(ui["outside_world_comparisons"])==8,"Original real-client success incomplete")
    require(all(x.get("validated") is True for x in ui["identities"].values()),"Original exact runtime not verified")
    product=a.delivery.resolve();jars=list(product.glob("*.jar"));require(len(jars)==1 and jars[0].name==pins["jar"]["filename"] and jars[0].stat().st_size==pins["jar"]["bytes"] and sha256(jars[0])==pins["jar"]["sha256"],"Exact existing product unavailable")
    build=read_json(product/"build-identity.json");require(build==index["build_identity"] and build.get("gameplay_entries_unchanged") is True and build.get("metadata_version_only") is True and len(build["unchanged_entries"])==54,"Original production byte comparison differs")
    result={"verified":True,"current_run":current,"source":pins,"jar":pins["jar"],"original_files_unchanged":True,"validated_files":validated,"original_jobs":[{"name":j["name"],"id":str(j["id"]),"conclusion":j["conclusion"]} for j in jobs],"execution":"Only the missing compact unhovered scrolling view is eligible. No product rebuild, normal-scale test, Save, Reload, permission or gameplay case is repeated."}
    target=ROOT/"build/ui-compact-reuse.json";target.parent.mkdir(parents=True,exist_ok=True);target.write_text(json.dumps(result,indent=2)+"\n")
    print(json.dumps({"verified":True,"preserved_files":len(validated),"jar":pins["jar"],"known_gap":pins["known_analysis_gap"]},indent=2))

if __name__=="__main__":main()
