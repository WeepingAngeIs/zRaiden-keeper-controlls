"""Compare the new hosted UI-only candidate with the exact previous product."""
import argparse
import hashlib
import json
import os
from pathlib import Path
import shutil
import zipfile
from live_evidence_plan import require

OLD_SHA = "8abc674711bde9e23cfa30077f96070dddbf9dd840705400fd209f3fb0f76a4b"

def main():
    parser=argparse.ArgumentParser(description=__doc__)
    for n in ("old","candidate","output"): parser.add_argument("--"+n,type=Path,required=True)
    a=parser.parse_args()
    require(os.environ.get("GITHUB_ACTIONS")=="true" and os.environ.get("RUNNER_ENVIRONMENT")=="github-hosted","Hosted product comparison only")
    old=list(a.old.glob("*.jar"));require(len(old)==1,"Exactly one original archive required")
    require(old[0].stat().st_size==104618 and hashlib.sha256(old[0].read_bytes()).hexdigest()==OLD_SHA,"Original beta.2 archive differs")
    require(a.candidate.name=="Raid-Den-Keeper-Controls-1.21.1-neoforge-0.1.0-beta.3.jar","Unexpected new candidate")
    with zipfile.ZipFile(old[0]) as before,zipfile.ZipFile(a.candidate) as after:
        names={n for n in before.namelist() if not n.endswith("/")}
        require(names=={n for n in after.namelist() if not n.endswith("/")},"Production archive entry set changed")
        changed=[];unchanged=[]
        for n in sorted(names):
            require(not any(t in n for t in ("/uitest/","/livetest/","/adventureclient/","/adventureserver/","/verification/","/gametest/")),"Fixture code leaked into product")
            x,y=before.read(n),after.read(n)
            if x==y: unchanged.append({"path":n,"sha256":hashlib.sha256(y).hexdigest()});continue
            if n=="META-INF/neoforge.mods.toml":
                require(y==x.replace(b'version="0.1.0-beta.2"',b'version="0.1.0-beta.3"'),"Metadata changed beyond product version")
            else:
                require(n.startswith("dev/anya/raidkeeper/client/KeeperSettingsScreen") and n.endswith(".class"),"Non-screen production bytes changed: "+n)
            changed.append({"path":n,"before_sha256":hashlib.sha256(x).hexdigest(),"after_sha256":hashlib.sha256(y).hexdigest()})
        require(any(n["path"].endswith("KeeperSettingsScreen.class") for n in changed),"New screen was not packaged")
    a.output.mkdir(parents=True,exist_ok=True)
    target=a.output/a.candidate.name;require(not target.exists(),"Candidate delivery must start empty")
    shutil.copyfile(a.candidate,target)
    jar={"filename":target.name,"bytes":target.stat().st_size,"sha256":hashlib.sha256(target.read_bytes()).hexdigest()}
    result={"verified":True,"jar":jar,"repository":os.environ["GITHUB_REPOSITORY"],"commit":os.environ["GITHUB_SHA"],"run_id":os.environ["GITHUB_RUN_ID"],
            "run_url":f"https://github.com/{os.environ['GITHUB_REPOSITORY']}/actions/runs/{os.environ['GITHUB_RUN_ID']}",
            "previous_jar_sha256":OLD_SHA,"gameplay_entries_unchanged":True,"metadata_version_only":True,
            "changed_entries":changed,"unchanged_entries":unchanged,
            "scope":"Only KeeperSettingsScreen class family and the displayed product version differ. Every other packaged entry, including server gameplay, permission/network handlers and preset resources, is byte-identical to beta.2. Prior game results retain their original beta.2 provenance."}
    (a.output/"build-identity.json").write_text(json.dumps(result,indent=2)+"\n")
    (a.output/"SHA256SUMS").write_text(jar["sha256"]+"  "+jar["filename"]+"\n")
    print(json.dumps({"jar":jar,"unchanged_entries":len(unchanged),"changed_entries":[x["path"] for x in changed]},indent=2))

if __name__=="__main__":main()
