"""Consolidate existing hosted evidence without running Minecraft or making captures.

Hosted invocation (all input directories are downloaded Actions artifacts)::

    python3 ci/collect_evidence.py --build-evidence incoming/build \
        --optional-evidence incoming/optional --visual-evidence incoming/visual \
        --delivery incoming/jar --output build/test-evidence \
        --build-conclusion success --optional-conclusion success \
        --visual-conclusion success

Current identity defaults to GITHUB_REPOSITORY, GITHUB_RUN_ID and GITHUB_SHA;
--repository, --run-id and --commit override those values. Conclusions are the
current workflow's needs.<job>.result values, never inferred from old reports.
The base folder can supply build-evidence-provenance.json for validated reuse of
an original successful build. Its run/commit remains the identity of those old
reports and the unchanged JAR; the continuation job has its own conclusion.
The visual folder supplies capture-provenance.json with run_id, run_url, commit,
reused, job_conclusion, ui_paths_unchanged, source_artifact and capture_validated.
An optional capture-reuse.json sidecar records current validation without changing
the original metadata. That original capture identity remains distinct from the
current run when screenshots are reused.

The output must be new or empty. Only allowlisted evidence files are copied;
worlds, player data, configuration, options and authentication files are excluded.
JAR bytes remain in the separate delivery artifact; their exact identity is indexed.
Runtime identities are copied from the actual job reports, including the original
visual report when captures are reused. The collector compares reported product
JAR filename/size/hash against the delivery artifact; it never invents class origins.
"""

import argparse
from datetime import datetime, timezone
import hashlib
import json
import os
from pathlib import Path
import re
import shutil
import xml.etree.ElementTree as ET


ARTIFACT_NAME = "Raid-Den-Keeper-Controls-test-evidence"
REQUIRED_VISUAL_SCENARIOS = 9
VISUAL_SCOPE = (
    "Visual demo only: actual Minecraft renders of the production settings screen "
    "using disconnected synthetic snapshots. No world, server connection or network "
    "actions; these captures do not establish permissions, persistence, generation, "
    "den protection, client/server round trips or raid behavior."
)
BLOCKED_PARTS = {
    "world", "worlds", "saves", "playerdata", "advancements", "stats", "region",
    "poi", "entities", "config", "configs", "auth", "accounts", "credentials",
    "session", "sessions", "secrets", "tokens", "options", "binary",
}
BLOCKED_FILES = {
    "options.txt", "optionsof.txt", "servers.dat", "usercache.json", "ops.json",
    "whitelist.json", "banned-players.json", "banned-ips.json", "server.properties",
    "eula.txt", "launcher_accounts.json", "launcher_profiles.json", "session.json",
    "credentials.json", "auth.json", "tokens.json",
}
RESULT_NAMES = {
    "visual-fixtures-result.json", "capture-provenance.json", "capture-reuse.json", "integration.json",
    "restart.json", "optional-dimensions.json", "raidkeeper-gametest-results.json",
    "dependencies.sha256", "build-evidence-provenance.json",
}
REPORT_EXTENSIONS = {".json", ".xml", ".html", ".css", ".js", ".png", ".svg", ".txt", ".sha256"}


def digest(path):
    result = hashlib.sha256()
    with path.open("rb") as stream:
        for block in iter(lambda: stream.read(1024 * 1024), b""):
            result.update(block)
    return result.hexdigest()


def evidence_kind(relative):
    parts = [part.lower() for part in relative.parts]
    if any(part.startswith(".") or part in BLOCKED_PARTS for part in parts):
        return None
    if relative.name.lower() in BLOCKED_FILES:
        return None
    if relative.name.lower().split(".", 1)[0] in BLOCKED_PARTS:
        return None
    if relative.name in RESULT_NAMES:
        return "result" if relative.suffix == ".json" else "dependency-checksums"
    if relative.name.startswith("runtime-identity-") and relative.suffix.lower() == ".json":
        return "runtime-identity"
    if "screenshots" in parts and relative.suffix.lower() == ".png":
        return "screenshot"
    if relative.name.endswith((".log", ".log.gz")):
        return "log"
    if "crash-reports" in parts and relative.suffix.lower() == ".txt":
        return "crash-report"
    if any(part in {"reports", "test-results", "runtime-evidence"} for part in parts):
        if relative.suffix.lower() in REPORT_EXTENSIONS:
            return "report"
    return None


def collect(source, label, output, warnings):
    files = []
    if not source.is_dir():
        warnings.append(f"{label}: downloaded evidence directory is absent.")
        return files
    for folder, directories, names in os.walk(source, followlinks=False):
        directories[:] = sorted(name for name in directories
                                if not name.startswith(".") and name.lower() not in BLOCKED_PARTS
                                and not (Path(folder) / name).is_symlink())
        for name in sorted(names):
            path = Path(folder) / name
            relative = path.relative_to(source)
            kind = evidence_kind(relative)
            if not kind or path.is_symlink() or not path.is_file():
                continue
            if any(character in relative.as_posix() for character in "\n\r\\"):
                warnings.append(f"{label}: skipped a filename unsuitable for a checksum manifest.")
                continue
            target = output / label / relative
            target.parent.mkdir(parents=True, exist_ok=True)
            original_hash = digest(path)
            shutil.copyfile(path, target)
            if digest(target) != original_hash:
                raise RuntimeError(f"Copied evidence differs from its source: {label}/{relative}")
            files.append({"path": target.relative_to(output).as_posix(), "source": label,
                          "kind": kind, "bytes": target.stat().st_size, "sha256": original_hash})
    return files


def read_json(path, warnings):
    try:
        value = json.loads(path.read_text(encoding="utf-8"))
        if not isinstance(value, dict):
            raise ValueError("expected a JSON object")
        return value
    except (OSError, ValueError) as error:
        warnings.append(f"Cannot read {path.name}: {error}")
        return None


def unique_named(files, source, name, warnings):
    matches = [item for item in files if item["source"] == source and Path(item["path"]).name == name]
    if len(matches) != 1:
        warnings.append(f"{source}: expected one {name}, found {len(matches)}.")
        return None
    return matches[0]["path"]


def build_evidence_source(files, output, current, warnings):
    """Keep original build identity separate from a continuation's reuse job."""
    matches = [item for item in files if item["source"] == "build"
               and Path(item["path"]).name == "build-evidence-provenance.json"]
    if not matches:
        return {"provenance_path": None, "provenance": None, "validated": None,
                "identity": {**current, "job_name": "build", "reused": False}}
    path = matches[0]["path"] if len(matches) == 1 else None
    provenance = read_json(output / path, warnings) if path else None
    value = provenance or {}
    run_id = str(value.get("run_id", ""))
    expected_url = f"https://github.com/{current['repository']}/actions/runs/{run_id}"
    valid = (len(matches) == 1 and value.get("schema_version") == 1
             and value.get("repository") == current["repository"] and run_id.isdigit()
             and value.get("run_url") == expected_url
             and re.fullmatch(r"[0-9a-f]{40}", str(value.get("commit", ""))) is not None
             and value.get("job_name") == "build" and value.get("job_conclusion") == "success"
             and value.get("reused") is True and value.get("input_comparison_verified") is True
             and value.get("source_artifact") == "Raid-Den-Keeper-Controls-build-evidence"
             and str(value.get("source_artifact_id", "")).isdigit()
             and isinstance(value.get("compared_paths"), list) and bool(value["compared_paths"])
             and isinstance(value.get("validated_reports"), list) and bool(value["validated_reports"])
             and isinstance(value.get("jar"), dict)
             and value.get("current_run_id") == current["run_id"]
             and value.get("current_commit") == current["commit"]
             and value.get("current_run_url") == current["run_url"])
    if not valid:
        warnings.append("Reused build evidence has invalid or ambiguous provenance; its original run/commit is unestablished.")
        identity = {"repository": current["repository"], "run_id": "unknown", "run_url": "unknown",
                    "commit": "unknown", "job_name": "build", "reused": True,
                    "provenance_validated": False}
    else:
        identity = {key: value[key] for key in ("repository", "run_id", "run_url", "commit", "job_name",
                                               "job_conclusion", "reused", "source_artifact", "source_artifact_id")}
        identity["provenance_validated"] = True
    return {"provenance_path": path, "provenance": provenance, "validated": valid, "identity": identity}


def visual_index(files, output, current, warnings):
    report_path = unique_named(files, "visual", "visual-fixtures-result.json", warnings)
    provenance_path = unique_named(files, "visual", "capture-provenance.json", warnings)
    report = read_json(output / report_path, warnings) if report_path else None
    provenance = read_json(output / provenance_path, warnings) if provenance_path else None
    capture = dict(provenance or {})
    reuse_matches = [item for item in files if item["source"] == "visual"
                     and Path(item["path"]).name == "capture-reuse.json"]
    reuse_path = reuse_matches[0]["path"] if len(reuse_matches) == 1 else None
    reuse = read_json(output / reuse_path, warnings) if reuse_path else None
    reuse_validated = None
    if reuse_matches:
        value = reuse or {}
        reuse_validated = (len(reuse_matches) == 1 and provenance_path is not None and report_path is not None
                           and all(value.get(key) == capture.get(key) for key in
                                   ("run_id", "run_url", "commit", "source_artifact", "job_conclusion"))
                           and value.get("job_conclusion") == "success"
                           and all(value.get(key) is True for key in
                                   ("reused", "ui_paths_unchanged", "capture_validated"))
                           and value.get("required_scenario_count") == REQUIRED_VISUAL_SCENARIOS
                           and str(value.get("source_artifact_id", "")).isdigit()
                           and value.get("verification_run_id") == current["run_id"]
                           and value.get("verification_run_url") == current["run_url"]
                           and value.get("verification_commit") == current["commit"]
                           and value.get("original_provenance") == "capture-provenance.json"
                           and value.get("original_provenance_sha256") == digest(output / provenance_path)
                           and value.get("original_report_sha256") == digest(output / report_path))
        if reuse_validated:
            capture.update(value)
        else:
            warnings.append("Visual reuse provenance is invalid or ambiguous; current reuse validation is unestablished.")
            capture["capture_validated"] = False
    for field in ("run_id", "run_url", "commit", "reused", "job_conclusion", "ui_paths_unchanged", "source_artifact", "capture_validated"):
        if field not in capture:
            warnings.append(f"Visual capture provenance is missing {field}; it is not inferred from this run.")
    scenarios = []
    for scenario in (report or {}).get("scenarios", []):
        item = dict(scenario)
        matches = [entry for entry in files if entry["source"] == "visual"
                   and entry["kind"] == "screenshot"
                   and Path(entry["path"]).name == scenario.get("screenshot")]
        item["screenshot_path"] = matches[0]["path"] if len(matches) == 1 else None
        item["screenshot_sha256"] = matches[0]["sha256"] if len(matches) == 1 else None
        item["capture"] = capture
        item["scope"] = VISUAL_SCOPE
        if item["screenshot_path"] is None:
            warnings.append(f"Visual scenario {scenario.get('name', 'unknown')} has no uniquely matching PNG.")
        scenarios.append(item)
    validated = (capture.get("capture_validated") is True and (report or {}).get("passed") is True
                 and (report or {}).get("fixtureOnly") is True and (report or {}).get("syntheticSettings") is True
                 and (report or {}).get("worldOpened") is False and (report or {}).get("serverConnected") is False
                 and (report or {}).get("networkActionsInvoked") == 0
                 and len(scenarios) == REQUIRED_VISUAL_SCENARIOS and all(item["screenshot_path"] for item in scenarios))
    if not validated:
        warnings.append("The visual gallery is not a validated complete capture set; inspect its original report and provenance.")
    return {"scope": VISUAL_SCOPE, "report_path": report_path,
            "provenance_path": provenance_path, "original_capture_provenance": provenance,
            "reuse_provenance_path": reuse_path, "reuse_provenance": reuse,
            "reuse_provenance_validated": reuse_validated, "capture": capture,
            "validated_complete_capture_set": validated,
            "required_scenario_count": REQUIRED_VISUAL_SCENARIOS,
            "reported_passed": (report or {}).get("passed"),
            "reported_fixture_only": (report or {}).get("fixtureOnly"),
            "reported_synthetic_settings": (report or {}).get("syntheticSettings"),
            "reported_world_opened": (report or {}).get("worldOpened"),
            "reported_server_connected": (report or {}).get("serverConnected"),
            "reported_network_actions": (report or {}).get("networkActionsInvoked"),
            "reported_close_restored_parent": (report or {}).get("closeRestoredParent"),
            "runtime_identity": (report or {}).get("runtime_identity"),
            "scenarios": scenarios}


def headless_index(files, output, origins, warnings):
    reports, seen = [], {}
    for item in files:
        if item["source"] not in {"build", "optional-dimensions"} or not item["path"].endswith(".json"):
            continue
        value = read_json(output / item["path"], warnings)
        if not value or not isinstance(value.get("checks"), list):
            continue
        key = (item["source"], item["sha256"])
        if key in seen:
            seen[key]["report_paths"].append(item["path"])
            continue
        report = {"job": item["source"], "job_identity": origins[item["source"]],
                  "report_paths": [item["path"]], "status": value.get("status", "unknown"),
                  "phase": value.get("phase", "unknown"), "checks": value["checks"],
                  "limitations": value.get("limitations", []), "error": value.get("error"),
                  "reported_versions": {key: value[key] for key in
                                        ("minecraft", "neoforge", "cobblemon", "raidDens") if key in value},
                  "runtime_identity": value.get("runtime_identity"),
                  "scope": "Headless server assertions and logs; no screenshot was captured for these checks."}
        reports.append(report)
        seen[key] = report
    return reports


def runtime_documents(files, output, warnings):
    documents = []
    for item in files:
        if item["kind"] != "runtime-identity":
            continue
        value = read_json(output / item["path"], warnings)
        documents.append({"source": item["source"], "path": item["path"],
                          "sha256": item["sha256"], "document": value})
    return documents


def compare_runtime(identity, delivery, label, warnings):
    comparison = {"reported_verified": None, "delivery_jar_matches_runtime": None,
                  "matched_delivery_filename": None}
    if not isinstance(identity, dict):
        warnings.append(f"{label}: no runtime identity object was recorded; packaged production origin is unestablished.")
        return comparison
    comparison["reported_verified"] = identity.get("verified")
    if identity.get("verified") is not True:
        warnings.append(f"{label}: the runtime probe did not report successful identity verification.")
    if identity.get("schema_version") != 1:
        warnings.append(f"{label}: runtime identity schema is not 1; original fields are retained without interpretation.")
        return comparison
    packaged = identity.get("packaged_jar")
    if not isinstance(packaged, dict):
        warnings.append(f"{label}: the runtime report has no packaged-JAR identity.")
        return comparison
    for flag in ("origin_matches_expected", "resources_verified", "tests_excluded"):
        if packaged.get(flag) is not True:
            warnings.append(f"{label}: packaged-JAR {flag} was not recorded as true.")
    if not delivery.get("available"):
        return comparison
    expected = [jar for jar in delivery.get("jars", [])
                if jar["filename"] == packaged.get("filename")
                and jar["bytes"] == packaged.get("bytes") and jar["sha256"] == packaged.get("sha256")]
    comparison["delivery_jar_matches_runtime"] = len(expected) == 1
    if len(expected) == 1:
        comparison["matched_delivery_filename"] = expected[0]["filename"]
    else:
        warnings.append(f"{label}: reported runtime product JAR does not uniquely match delivery filename, size and SHA-256.")
    return comparison


def junit_index(files, output, warnings):
    suites = []
    for item in files:
        if item["source"] != "build" or not Path(item["path"]).name.startswith("TEST-") or not item["path"].endswith(".xml"):
            continue
        try:
            root = ET.parse(output / item["path"]).getroot()
            cases = []
            for case in root.iter("testcase"):
                status = "passed"
                for marker in ("skipped", "failure", "error"):
                    if case.find(marker) is not None:
                        status = marker
                cases.append({"name": case.get("name"), "class": case.get("classname"), "status": status})
            suites.append({"report_path": item["path"], "name": root.get("name"),
                           "reported_counts": dict(root.attrib), "cases": cases})
        except (OSError, ET.ParseError) as error:
            warnings.append(f"Cannot parse JUnit report {item['path']}: {error}")
    return suites


def jar_index(delivery, current, build_source, warnings):
    if delivery is None or not delivery.is_dir():
        return {"available": False, "note": "No exact-JAR delivery folder was available to this collector."}
    def identity_file(name):
        path = delivery / name
        return path.read_text(encoding="utf-8").strip() if path.is_file() and not path.is_symlink() else None
    declared = {}
    for line in (identity_file("SHA256SUMS") or "").splitlines():
        fields = line.split(maxsplit=1)
        if len(fields) == 2:
            declared[Path(fields[1].lstrip("*")).name] = fields[0]
    jars = []
    for path in sorted(delivery.glob("*.jar")):
        if path.is_symlink() or not path.is_file():
            continue
        actual = digest(path)
        matches = actual == declared[path.name] if path.name in declared else None
        if matches is False:
            warnings.append(f"Delivery checksum mismatch: {path.name}.")
        jars.append({"filename": path.name, "bytes": path.stat().st_size, "sha256": actual,
                     "declared_sha256": declared.get(path.name), "declared_checksum_matches": matches})
    commit, run_url = identity_file("commit.txt"), identity_file("run.txt")
    origin = build_source["identity"]
    if commit != origin["commit"] or run_url != origin["run_url"]:
        warnings.append("The exact-JAR delivery commit/run differs from the validated original build evidence identity.")
    if build_source["provenance"] is not None:
        expected = build_source["provenance"].get("jar", {})
        matches = [jar for jar in jars if all(jar[key] == expected.get(key) for key in ("filename", "bytes", "sha256"))]
        if build_source["validated"] is not True or len(matches) != 1 or len(jars) != 1:
            warnings.append("The delivery JAR does not uniquely match validated reused-build provenance.")
    return {"available": bool(jars), "artifact": "Raid-Den-Keeper-Controls-test-jar",
            "commit": commit, "run_url": run_url, "jars": jars,
            "reused": origin["reused"], "source_provenance_validated": build_source["validated"],
            "verification_run": current,
            "note": "JAR bytes are in the separate named delivery artifact; this bundle records their exact identity."}


def cell(value):
    if value is None:
        return "unknown"
    return str(value).replace("|", "\\|").replace("\r", " ").replace("\n", " ")


def runtime_markdown(identity, comparison):
    lines = ["", "#### Recorded runtime identity", ""]
    if not isinstance(identity, dict):
        return lines + ["No runtime identity object was recorded. The product JAR's loaded origin and exact runtime versions are unestablished for this report."]
    lines += [f"Runtime probe reported verified: **{cell(identity.get('verified'))}**. "
              f"Collector comparison of product filename, bytes and SHA-256 with the exact delivery JAR: "
              f"**{cell(comparison.get('delivery_jar_matches_runtime'))}**.", "",
              "The runtime probe records loaded class/resource origins. The collector preserves those observations and compares the reported product identity with the downloaded delivery bytes; it does not execute the JAR."]
    errors = identity.get("validation_errors")
    if errors:
        lines += ["", f"Reported identity validation errors: {cell(errors)}"]
    if identity.get("error"):
        lines += ["", f"Reported runtime probe error: {cell(identity['error'])}"]
    for title, key in (("Packaged production JAR", "packaged_jar"), ("Java runtime", "java")):
        value = identity.get(key)
        if isinstance(value, dict):
            lines += ["", f"**{title}**", "", "| Recorded field | Value |", "| --- | --- |"]
            lines += [f"| {cell(field)} | `{cell(recorded)}` |" for field, recorded in value.items()]
    mods = identity.get("loaded_mods")
    expected = identity.get("expected_versions")
    if isinstance(mods, dict):
        lines += ["", "**Loaded mods**", "",
                  "| Mod ID | Recorded version | Expected version | Recorded artifact | Bytes | SHA-256 | Packaged file |",
                  "| --- | --- | --- | --- | ---: | --- | --- |"]
        for mod_id, mod in mods.items():
            if not isinstance(mod, dict):
                continue
            expected_version = expected.get(mod_id) if isinstance(expected, dict) else None
            lines.append(f"| `{cell(mod_id)}` | {cell(mod.get('version'))} | {cell(expected_version)} | "
                         f"`{cell(mod.get('file'))}` | {cell(mod.get('bytes'))} | `{cell(mod.get('sha256'))}` | "
                         f"{cell(mod.get('packaged_file'))} |")
    origins = identity.get("class_origins")
    if isinstance(origins, list):
        lines += ["", "**Production class origins**", "",
                  "| Class | Code source | Resolved archive | Matches expected origin |",
                  "| --- | --- | --- | --- |"]
        for origin in origins:
            if isinstance(origin, dict):
                lines.append(f"| `{cell(origin.get('class'))}` | `{cell(origin.get('code_source'))}` | "
                             f"`{cell(origin.get('resolved_archive'))}` | "
                             f"{cell(origin.get('origin_matches_expected'))} |")
    resources = identity.get("resources")
    if isinstance(resources, list):
        lines += ["", "**Production resource origins**", "",
                  "| Resource | Source URI | SHA-256 | Matches packaged bytes |", "| --- | --- | --- | --- |"]
        for resource in resources:
            if isinstance(resource, dict):
                lines.append(f"| `{cell(resource.get('path'))}` | `{cell(resource.get('source_uri'))}` | "
                             f"`{cell(resource.get('sha256'))}` | {cell(resource.get('matches_packaged_bytes'))} |")
    lines += ["", "All runtime identity fields, including pinned dependency hashes and validation details, are preserved in index.json and the original result documents."]
    return lines


def markdown(index):
    current, visual = index["current_run"], index["visual"]
    capture = visual["capture"]
    lines = [f"# {ARTIFACT_NAME}", "", "## Evidence identity", "",
             f"Current verification/consolidation run: {current['run_url']}  ",
             f"Current verification/consolidation commit: `{current['commit']}`", "",
             "| Current job | Workflow conclusion |", "| --- | --- |"]
    for name, job in index["jobs"].items():
        lines.append(f"| {name} | {cell(job['conclusion'])} |")
    lines += ["", "A workflow conclusion and an individual assertion are separate facts. Missing, failed or skipped evidence is not a pass. A successful reuse job validates existing evidence; it does not rerun the original checks.",
              "", "| Evidence source | Original run | Original commit | Reused |",
              "| --- | --- | --- | --- |"]
    for name, origin in index["evidence_origins"].items():
        lines.append(f"| {cell(name)} | {cell(origin.get('run_url'))} | `{cell(origin.get('commit'))}` | {cell(origin.get('reused'))} |")
    base_source = index["base_evidence_source"]
    if base_source["provenance_path"]:
        lines += ["", f"[Original-build reuse provenance]({base_source['provenance_path']}); identity validated: **{cell(base_source['validated'])}**. Original reports, logs and JAR identity files are copied unchanged."]
    lines += ["", "## Original screen captures", "", VISUAL_SCOPE, "",
              f"Original capture run: {cell(capture.get('run_url'))}  ",
              f"Original capture commit: `{cell(capture.get('commit'))}`  ",
              f"Reused: **{cell(capture.get('reused'))}**; original job conclusion: **{cell(capture.get('job_conclusion'))}**; UI paths unchanged: **{cell(capture.get('ui_paths_unchanged'))}**.  ",
              f"Source artifact: `{cell(capture.get('source_artifact'))}`; visual report passed: **{cell(visual['reported_passed'])}**.  ",
              f"Validated complete capture set: **{cell(visual['validated_complete_capture_set'])}**.  ",
              f"Capture comparison: {cell(capture.get('comparison_reason'))}", "",
              "PNG bytes are copied unchanged. Each scenario below belongs to the original capture run and commit above, also recorded per scenario in index.json.", "",
              "| Scenario / original PNG | Selected dimension | Actual framebuffer / GUI | Requested / effective scale | View | Fixture details |",
              "| --- | --- | --- | --- | --- | --- |"]
    for scenario in visual["scenarios"]:
        name = cell(scenario.get("name"))
        link = f"[{name}]({scenario['screenshot_path']})" if scenario["screenshot_path"] else f"{name} — PNG missing"
        detail = "Absent optional dimension" if scenario.get("optionalDimensionAbsent") else "Synthetic present dimension"
        if scenario.get("syntheticErrorAndRestartWarning"):
            detail += "; synthetic error and restart warning"
        if scenario.get("nativeOverworldEntriesOmitted"):
            detail += "; raw Overworld entries omitted; native 1-in-256 rate and read-only default weights"
        lines.append(f"| {link} | `{cell(scenario.get('dimension'))}` | "
                     f"{cell(scenario.get('actualFramebufferWidth'))}×{cell(scenario.get('actualFramebufferHeight'))} / "
                     f"{cell(scenario.get('guiWidth'))}×{cell(scenario.get('guiHeight'))} | "
                     f"{cell(scenario.get('requestedGuiScale'))} / {cell(scenario.get('effectiveGuiScale'))} | "
                     f"{cell(scenario.get('view'))} | {detail} |")
    lines += runtime_markdown(visual.get("runtime_identity"), visual["runtime_identity_comparison"])
    lines += ["", "## Headless server checks", "",
              "These checks have logs and structured results, **no screenshots**. Each report retains its own original run and commit below. Reused base/restart reports are not attributed to the continuation's optional-world run."]
    if not index["headless_reports"]:
        lines += ["", "No structured headless result was available. Inspect the job conclusions and any copied logs; runtime success is unestablished."]
    for report in index["headless_reports"]:
        links = ", ".join(f"[result]({path})" for path in report["report_paths"])
        origin = report["job_identity"]
        lines += ["", f"### {report['job']} / {cell(report['phase'])}", "",
                  f"Reported status: **{cell(report['status'])}**. Original report: {links}.", "",
                  f"Original run: {cell(origin.get('run_url'))}  ",
                  f"Original commit: `{cell(origin.get('commit'))}`; reused: **{cell(origin.get('reused'))}**.", "",
                  "| Check | Recorded status | Actual scope |", "| --- | --- | --- |"]
        for check in report["checks"]:
            lines.append(f"| {cell(check.get('check'))} | {cell(check.get('status'))} | {cell(check.get('scope'))} |")
        if report["error"]:
            lines += ["", f"Reported error: {cell(report['error'])}"]
        if report["limitations"]:
            lines += ["", "Reported limitations:", ""] + [f"- {cell(limit)}" for limit in report["limitations"]]
        if report["reported_versions"]:
            lines += ["", f"Top-level version fields from this result: {cell(report['reported_versions'])}."]
        lines += runtime_markdown(report.get("runtime_identity"), report["runtime_identity_comparison"])
    if index["runtime_identity_documents"]:
        lines += ["", "## Original runtime identity documents", "",
                  "These are unchanged probe records from each downloaded job. Their original identities remain distinct from the current consolidation, including reused base/restart and visual records.", "",
                  "| Source job | Original run / commit | Raw identity record | Reported verified | Exact delivery JAR matches |",
                  "| --- | --- | --- | --- | --- |"]
        for item in index["runtime_identity_documents"]:
            comparison = item["runtime_identity_comparison"]
            origin = item["job_identity"]
            lines.append(f"| {cell(item['source'])} | {cell(origin.get('run_url'))} / `{cell(origin.get('commit'))}` | [{item['path']}]({item['path']}) | "
                         f"{cell(comparison.get('reported_verified'))} | {cell(comparison.get('delivery_jar_matches_runtime'))} |")
    lines += ["", "## Unit-test reports", "",
              "Unit tests are headless and have no screenshots. The tables reproduce JUnit outcomes; they do not establish Minecraft runtime behavior."]
    for suite in index["junit_suites"]:
        origin = suite["job_identity"]
        lines += ["", f"### {cell(suite['name'])}", "", f"[Original JUnit XML]({suite['report_path']})", "",
                  f"Original run: {cell(origin.get('run_url'))}  ",
                  f"Original commit: `{cell(origin.get('commit'))}`; reused: **{cell(origin.get('reused'))}**.", "",
                  "| Test | Recorded status |", "| --- | --- |"]
        lines += [f"| {cell(case['name'])} | {cell(case['status'])} |" for case in suite["cases"]]
    lines += ["", "## Exact test JAR", "", index["jar_delivery"]["note"]]
    delivery = index["jar_delivery"]
    if delivery["available"]:
        lines += ["", f"Delivery run: {cell(delivery.get('run_url'))}  ",
                  f"Delivery commit: `{cell(delivery.get('commit'))}`", "",
                  "| Filename | Bytes | SHA-256 | Delivery checksum matches |", "| --- | ---: | --- | --- |"]
        lines += [f"| `{jar['filename']}` | {jar['bytes']} | `{jar['sha256']}` | {cell(jar['declared_checksum_matches'])} |"
                  for jar in delivery["jars"]]
    logs = [item for item in index["files"] if item["kind"] in {"log", "crash-report"}]
    lines += ["", "## Logs and file integrity", "",
              "index.json lists every copied file with its source job, byte count and SHA-256. SHA256SUMS covers every copied file plus EVIDENCE.md and index.json; the checksum manifest excludes itself.", ""]
    lines += [f"- [{item['path']}]({item['path']})" for item in logs]
    if index["warnings"]:
        lines += ["", "## Missing or inconsistent evidence", ""]
        lines += [f"- {cell(warning)}" for warning in index["warnings"]]
    return "\n".join(lines) + "\n"


def main():
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    for name in ("build-evidence", "optional-evidence", "visual-evidence", "output"):
        parser.add_argument(f"--{name}", type=Path, required=True)
    parser.add_argument("--delivery", type=Path)
    for name, variable in (("repository", "GITHUB_REPOSITORY"), ("run-id", "GITHUB_RUN_ID"), ("commit", "GITHUB_SHA")):
        parser.add_argument(f"--{name}", default=os.environ.get(variable, "unknown"))
    for name in ("build", "optional", "visual"):
        parser.add_argument(f"--{name}-conclusion", default="unknown")
    args = parser.parse_args()
    output = args.output.resolve()
    sources = {"build": args.build_evidence.resolve(), "optional-dimensions": args.optional_evidence.resolve(),
               "visual": args.visual_evidence.resolve()}
    if any(source == output or source in output.parents or output in source.parents for source in sources.values()):
        parser.error("Output must be separate from every input evidence directory.")
    if output.exists() and (not output.is_dir() or any(output.iterdir())):
        parser.error("Output must be new or empty; existing evidence will not be deleted.")
    output.mkdir(parents=True, exist_ok=True)
    warnings, files = [], []
    for label, source in sources.items():
        files.extend(collect(source, label, output, warnings))
    current = {"repository": args.repository, "run_id": args.run_id, "commit": args.commit,
               "run_url": f"https://github.com/{args.repository}/actions/runs/{args.run_id}"}
    jobs = {"build": {"conclusion": args.build_conclusion, **current},
            "optional-dimensions": {"conclusion": args.optional_conclusion, **current},
            "visual-layout": {"conclusion": args.visual_conclusion, **current}}
    base_source = build_evidence_source(files, output, current, warnings)
    visual = visual_index(files, output, current, warnings)
    origins = {"build": base_source["identity"],
               "optional-dimensions": {**current, "job_name": "optional-dimensions", "reused": False},
               "visual": visual["capture"]}
    index = {"schema_version": 3, "artifact_name": ARTIFACT_NAME,
             "generated_at_utc": datetime.now(timezone.utc).isoformat(), "current_run": current, "jobs": jobs,
             "base_evidence_source": base_source, "evidence_origins": origins,
             "visual": visual,
             "headless_reports": headless_index(files, output, origins, warnings),
             "runtime_identity_documents": runtime_documents(files, output, warnings),
             "junit_suites": junit_index(files, output, warnings),
             "jar_delivery": jar_index(args.delivery, current, base_source, warnings),
             "files": files, "warnings": warnings}
    visual["runtime_identity_comparison"] = compare_runtime(visual.get("runtime_identity"), index["jar_delivery"],
                                                             "Original visual capture", warnings)
    for report in index["headless_reports"]:
        report["runtime_identity_comparison"] = compare_runtime(report.get("runtime_identity"), index["jar_delivery"],
                                                                 f"{report['job']}/{report['phase']}", warnings)
    for item in index["runtime_identity_documents"]:
        value = item["document"]
        identity = value.get("runtime_identity", value) if isinstance(value, dict) else None
        item["runtime_identity_comparison"] = compare_runtime(identity, index["jar_delivery"], item["path"], warnings)
        item["job_identity"] = origins[item["source"]]
    for suite in index["junit_suites"]:
        suite["job_identity"] = origins["build"]
    (output / "EVIDENCE.md").write_text(markdown(index), encoding="utf-8")
    (output / "index.json").write_text(json.dumps(index, indent=2, ensure_ascii=False) + "\n", encoding="utf-8")
    manifest = [f"{digest(path)}  {path.relative_to(output).as_posix()}"
                for path in sorted(output.rglob("*")) if path.is_file() and path.name != "SHA256SUMS"]
    (output / "SHA256SUMS").write_text("\n".join(manifest) + "\n", encoding="utf-8")
    print(json.dumps({"artifact_name": ARTIFACT_NAME, "copied_files": len(files),
                      "visual_scenarios": len(index["visual"]["scenarios"]),
                      "headless_reports": len(index["headless_reports"]), "warnings": warnings}, indent=2))


if __name__ == "__main__":
    main()
