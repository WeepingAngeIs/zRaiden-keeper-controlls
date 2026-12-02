"""Validate recovered evidence before the one unresolved native hover case."""
import argparse
import json
import os
from live_evidence_plan import ROOT, api, git, inventory, read_json, require, safe_relative, sha256


def main():
    p=argparse.ArgumentParser(description=__doc__)
    p.add_argument('--prior',required=True);p.add_argument('--delivery',required=True);p.add_argument('--failed',required=True);a=p.parse_args()
    require(os.environ.get('GITHUB_ACTIONS')=='true' and os.environ.get('RUNNER_ENVIRONMENT')=='github-hosted','Standard hosted fixture only')
    pins=read_json(ROOT/'ci/ui-hover-source.json')
    current={'repository':os.environ['GITHUB_REPOSITORY'],'run_id':os.environ['GITHUB_RUN_ID'],'commit':os.environ['GITHUB_SHA']}
    current['run_url']=f"https://github.com/{current['repository']}/actions/runs/{current['run_id']}"
    require(current['repository']==pins['repository'] and os.environ.get('GITHUB_REF')=='refs/heads/work/raid-den-keeper-controls','Existing authorized branch only')
    previous=read_json(ROOT/'build/ui-compact-reuse.json')
    require(previous.get('verified') is True and previous.get('current_run')==current and previous.get('jar')==pins['jar'],'Original candidate/UI reuse must already be verified')
    require(not git('diff','--name-only',pins['commit'],'HEAD','--','build.gradle','ci/collect_ui_evidence.py').strip(),'Runtime pins or 98% visual gate changed')
    run=api(pins,f"runs/{pins['run_id']}")
    require(run.get('status')=='completed' and run.get('conclusion')=='success' and run.get('head_sha')==pins['commit'],'Recovery run identity differs')
    jobs=api(pins,f"runs/{pins['run_id']}/jobs?filter=latest&per_page=100")
    require(jobs.get('total_count')==1 and {j['name']:j['conclusion'] for j in jobs.get('jobs',[])}=={'evidence-recovery':'success'},'Recovery job differs')
    artifact=api(pins,f"artifacts/{pins['artifact']['id']}");origin=artifact.get('workflow_run',{})
    require(str(artifact.get('id'))==pins['artifact']['id'] and artifact.get('name')==pins['artifact']['name'] and artifact.get('digest')==pins['artifact']['digest'] and artifact.get('size_in_bytes')==pins['artifact']['bytes'] and artifact.get('expired') is False and str(origin.get('id'))==pins['run_id'] and origin.get('head_sha')==pins['commit'],'Recovery artifact identity differs')
    prior=(ROOT/a.prior).resolve();delivery=(ROOT/a.delivery).resolve()
    require(sha256(prior/'index.json')==pins['index_sha256'] and sha256(prior/'SHA256SUMS')==pins['checksums_sha256'],'Recovery index/manifest changed')
    expected={}
    for line in (prior/'SHA256SUMS').read_text().splitlines():
        digest,name=line.split('  ',1);safe_relative(name)
        require(name not in expected and len(digest)==64,'Invalid recovery manifest');expected[name]=digest
    expected['SHA256SUMS']=pins['checksums_sha256'];actual=inventory(prior)
    require(set(actual)==set(expected) and len(actual)==pins['file_count'],'Recovered batch incomplete')
    validated=[]
    for name,path in sorted(actual.items()):
        require(sha256(path)==expected[name],'Recovered original bytes changed: '+name)
        validated.append({'path':name,'bytes':path.stat().st_size,'sha256':expected[name]})
    index=read_json(prior/'index.json')
    require(index.get('evidence_reconstructed') is True and index.get('ui_complete') is False and index.get('compact_visual_complete') is False and index.get('unhovered_assertion_supported') is False and index.get('prior_passing_world_comparisons')==8 and index.get('new_game_executions')==0 and index.get('jar')==pins['jar'],'Recovered result scope differs')
    jar=pins['jar'];target=delivery/jar['filename']
    require(target.stat().st_size==jar['bytes'] and sha256(target)==jar['sha256'],'Exact existing candidate unavailable')
    failure_pin=pins['native_motion_failure'];failed=(ROOT/a.failed).resolve()
    failed_run=api(pins,f"runs/{failure_pin['run_id']}")
    require(failed_run.get('status')=='completed' and failed_run.get('conclusion')=='failure' and failed_run.get('head_sha')==failure_pin['commit'],'Diagnosed input failure run differs')
    failed_jobs=api(pins,f"runs/{failure_pin['run_id']}/jobs?filter=latest&per_page=100")
    require({j['name']:j['conclusion'] for j in failed_jobs.get('jobs',[])}=={'compact-hover':'failure','evidence-batch':'success'},'Diagnosed attempt is not completed')
    failed_artifact=api(pins,f"artifacts/{failure_pin['artifact_id']}")
    require(failed_artifact.get('digest')==failure_pin['digest'] and failed_artifact.get('size_in_bytes')==failure_pin['bytes'] and failed_artifact.get('name')==failure_pin['artifact_name'] and failed_artifact.get('expired') is False and str(failed_artifact.get('workflow_run',{}).get('id'))==failure_pin['run_id'] and failed_artifact.get('workflow_run',{}).get('head_sha')==failure_pin['commit'],'Diagnosed artifact differs')
    failed_files=inventory(failed);failed_expected={x['path']:x for x in failure_pin['files']}
    require(set(failed_files)==set(failed_expected) and len(failed_files)==18,'Diagnosed original inventory differs')
    for name,path in failed_files.items():require(sha256(path)==failed_expected[name]['sha256'] and path.stat().st_size==failed_expected[name]['bytes'],'Diagnosed original changed: '+name)
    report=read_json(failed/'client-results.json');hover=report['settings']['compact_visual']['latest_hover']
    require(report.get('passed') is False and report.get('run_id')==failure_pin['run_id'] and report.get('commit')==failure_pin['commit'] and report.get('product_sha256')==jar['sha256'] and hover.get('native_x')==36 and hover.get('native_y')==24 and hover.get('effective_gui_x')==hover.get('render_mouse_x')==160 and hover.get('effective_gui_y')==hover.get('render_mouse_y')==120 and hover.get('tooltip_draws')==1 and hover.get('clear_at_noninteractive_strip') is False,'Native input mismatch is not the diagnosed failure')
    require({x['screenshot'] for x in report.get('scenarios',[])}=={'ui-10-compact-hover-world.png'},'Failed attempt unexpectedly captured the scrolled view')
    result={'verified':True,'current_run':current,'source':pins,'jar':jar,'validated_files':validated,'failed_native_input_files':failure_pin['files'],'original_files_unchanged':True,'scope':'Only compact scrolled native hover state via JDK native OS input and its same-run reference. Preserve the diagnosed GLFW failure. No successful UI/edit/permission/gameplay case repeated; no product rebuild.'}
    (ROOT/'build/ui-hover-reuse.json').write_text(json.dumps(result,indent=2)+'\n')
    print(json.dumps({'verified':True,'preserved_files':len(validated),'jar':jar,'unresolved_case':pins['known_analysis_gap']},indent=2))

if __name__=='__main__':main()
