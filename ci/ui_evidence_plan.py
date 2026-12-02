"""Validate the complete existing green batch without executing its scenarios."""
from __future__ import annotations

import argparse
import json
import os
from pathlib import Path

from live_evidence_plan import (ROOT, api, compare_inputs, inventory, read_json,
                                require, safe_relative, sha256, verify_delivery)


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--prior", type=Path, required=True)
    parser.add_argument("--delivery", type=Path, required=True)
    args = parser.parse_args()
    require(os.environ.get("GITHUB_ACTIONS") == "true", "Evidence reuse validation is hosted-only")
    pins = read_json(ROOT / "ci/ui-evidence-source.json")
    original = read_json(ROOT / pins["old_source_contract"])
    current = {"repository": os.environ["GITHUB_REPOSITORY"], "run_id": os.environ["GITHUB_RUN_ID"], "commit": os.environ["GITHUB_SHA"]}
    current["run_url"] = f"https://github.com/{current['repository']}/actions/runs/{current['run_id']}"
    require(current["repository"] == pins["repository"], "Different repository is not authorized")
    from live_evidence_plan import git, COMPARED_PATHS, runtime_dependencies
    changed = set(git("diff", "--name-only", pins["commit"], "HEAD", "--", *COMPARED_PATHS).splitlines())
    require(changed == {"src/main/java/dev/anya/raidkeeper/client/KeeperSettingsScreen.java", "gradle.properties"}, "Changes outside the authorized screen/version scope")
    old_properties = git("show", pins["commit"] + ":gradle.properties")
    require(git("show", "HEAD:gradle.properties") == old_properties.replace("mod_version=0.1.0-beta.2", "mod_version=0.1.0-beta.3"), "Unexpected build property change")
    require(runtime_dependencies(git("show", pins["commit"] + ":build.gradle"), original) == runtime_dependencies(git("show", "HEAD:build.gradle"), original), "Approved dependencies changed")
    require(not git("status", "--porcelain", "--", *COMPARED_PATHS, "build.gradle").strip(), "Source comparison requires a clean committed checkout")
    # Preserve the completed rendered fixture and its provenance as immutable source.
    from live_evidence_plan import git
    require(not git("diff", "--name-only", pins["commit"], "HEAD", "--", "src/livetest", "src/coexistserver", "src/coexistclient", "src/coexistcommon", "ci/coexist_fixture.py", "ci/collect_coexist_evidence.py", "ci/coexist_evidence_plan.py", "ci/coexist-evidence-source.json", "ci/live_fixture.py", "ci/collect_live_evidence.py", "ci/live_evidence_plan.py", "ci/live-evidence-source.json", "src/adventureserver/java/dev/anya/raidkeeper/adventureserver/AdventureExit.java", "src/adventureclient/java/dev/anya/raidkeeper/adventureclient/AdventureExitFlow.java", "ci/exit_evidence_plan.py", "ci/collect_exit_evidence.py", "ci/exit-evidence-source.json").strip(),
            "Already-passed connected fixture source changed")
    delivery = verify_delivery(args.delivery.resolve(), original)
    run = api(pins, f"runs/{pins['run_id']}")
    require(str(run.get("id")) == pins["run_id"] and run.get("head_sha") == pins["commit"]
            and run.get("status") == "completed" and run.get("conclusion") == "success", "Prior connected run is not green")
    jobs = api(pins, f"runs/{pins['run_id']}/jobs?filter=latest&per_page=100").get("jobs", [])
    require({job.get("name") for job in jobs} == {"defeat-client", "evidence-batch"}
            and all(job.get("conclusion") == "success" for job in jobs), "Prior connected job results differ")
    artifact = api(pins, f"artifacts/{pins['artifact']['id']}")
    require(str(artifact.get("id")) == pins["artifact"]["id"] and artifact.get("name") == pins["artifact"]["name"]
            and artifact.get("digest") == pins["artifact"]["digest"] and artifact.get("expired") is False
            and str(artifact.get("workflow_run", {}).get("id")) == pins["run_id"]
            and artifact.get("workflow_run", {}).get("head_sha") == pins["commit"], "Prior canonical artifact identity changed")
    prior = args.prior.resolve()
    require(sha256(prior / "index.json") == pins["prior_index_sha256"]
            and sha256(prior / "SHA256SUMS") == pins["prior_checksums_sha256"], "Prior canonical metadata bytes differ")
    actual = inventory(prior)
    expected = {}
    for line in (prior / "SHA256SUMS").read_text().splitlines():
        digest, name = line.split("  ", 1)
        safe_relative(name)
        require(name not in expected and len(digest) == 64, "Invalid original file manifest")
        expected[name] = digest
    expected["SHA256SUMS"] = pins["prior_checksums_sha256"]
    require(set(actual) == set(expected) and len(actual) == pins["prior_file_count"], "Missing or unexpected original evidence files")
    validated = []
    for name, path in sorted(actual.items()):
        require(sha256(path) == expected[name], f"Original evidence changed: {name}")
        validated.append({"path": name, "bytes": path.stat().st_size, "sha256": expected[name]})
    index = read_json(prior / "index.json")
    require(index.get("defeat_complete") is True and index.get("warnings") == []
            and index.get("current_run", {}).get("commit") == pins["commit"]
            and index.get("current_run", {}).get("run_id") == pins["run_id"], "Prior evidence did not establish connected completion")
    require(len(index.get("native_defeat", {}).get("screenshots", [])) == 15, "Prior completed adventure provenance differs")
    require(all(index.get("jar", {}).get(key) == value for key, value in original["jar"].items()), "Prior tested product differs")
    result = {"verified": True, "original_files_unchanged": True, "current_run": current, "source": pins,
              "jar": original["jar"], "original_build": original["original_build"], "delivery": delivery,
              "validated_files": validated, "prior_jobs": [{"name": job["name"], "id": str(job["id"]), "conclusion": job["conclusion"]} for job in jobs],
              "production_scope": "Only KeeperSettingsScreen source and beta.2-to-beta.3 version changed; hosted artifact byte comparison independently gates server/gameplay reuse.",
              "execution": "No previous game, unit, headless, restart, optional-world, screen, voluntary-exit or raid lifecycle scenario was executed again."}
    output = ROOT / "build/ui-prior-reuse.json"
    output.parent.mkdir(parents=True, exist_ok=True)
    output.write_text(json.dumps(result, indent=2) + "\n")
    print(json.dumps({"verified": True, "preserved_files": len(validated), "source_run": pins["run_url"], "product_sha256": original["jar"]["sha256"]}, indent=2))


if __name__ == "__main__":
    main()
