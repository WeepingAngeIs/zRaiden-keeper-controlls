"""Validate immutable beta.3 evidence before one isolated normal removal and reconnect, without running old tests."""
import argparse
import json
import os
from live_evidence_plan import ROOT, api, git, inventory, read_json, require, safe_relative, sha256


def main():
    p = argparse.ArgumentParser(description=__doc__)
    p.add_argument('--prior', required=True); p.add_argument('--delivery', required=True); a = p.parse_args()
    require(os.environ.get('GITHUB_ACTIONS') == 'true' and os.environ.get('RUNNER_ENVIRONMENT') == 'github-hosted', 'Standard hosted fixture only')
    pins = read_json(ROOT / 'ci/removal-reconnect-evidence-source.json')
    current = {'repository': os.environ['GITHUB_REPOSITORY'], 'run_id': os.environ['GITHUB_RUN_ID'], 'commit': os.environ['GITHUB_SHA']}
    current['run_url'] = f"https://github.com/{current['repository']}/actions/runs/{current['run_id']}"
    require(current['repository'] == pins['repository'] and os.environ.get('GITHUB_REF') == 'refs/heads/work/raid-den-keeper-controls', 'Existing authorized branch only')
    require(not git('diff','--name-only',pins['commit'],'HEAD','--','src/main','src/verification','gradle.properties','settings.gradle','gradle','ci/collect_ui_evidence.py').strip(), 'Product, runtime probe, dependency properties or 98% visual gate changed')
    run = api(pins, f"runs/{pins['run_id']}")
    require(run.get('status') == 'completed' and run.get('conclusion') == 'success' and run.get('head_sha') == pins['commit'], 'Prior successful run differs')
    artifact = api(pins, f"artifacts/{pins['artifact']['id']}")
    require(artifact.get('name') == pins['artifact']['name'] and artifact.get('digest') == pins['artifact']['digest']
            and artifact.get('size_in_bytes') == pins['artifact']['bytes'] and artifact.get('expired') is False
            and str(artifact.get('workflow_run',{}).get('id')) == pins['run_id'] and artifact.get('workflow_run',{}).get('head_sha') == pins['commit'], 'Prior original artifact differs')
    prior, delivery = (ROOT / a.prior).resolve(), (ROOT / a.delivery).resolve()
    require(sha256(prior/'index.json') == pins['index_sha256'] and sha256(prior/'SHA256SUMS') == pins['checksums_sha256'], 'Prior canonical index/manifest changed')
    expected = {}
    for line in (prior/'SHA256SUMS').read_text().splitlines():
        digest, name = line.split('  ',1); safe_relative(name)
        require(name not in expected and len(digest) == 64, 'Invalid prior manifest'); expected[name] = digest
    expected['SHA256SUMS'] = pins['checksums_sha256']; actual = inventory(prior)
    require(set(actual) == set(expected) and len(actual) == pins['file_count'], 'Prior original batch incomplete')
    validated = []
    for name, path in sorted(actual.items()):
        require(sha256(path) == expected[name], 'Prior original bytes changed: '+name)
        validated.append({'path': name, 'bytes': path.stat().st_size, 'sha256': expected[name]})
    index = read_json(prior/'index.json')
    require(index.get('ui_complete_reused') is True and index.get('compact_visual_complete_reused') is True and index.get('reconnect_complete_reused') is True and index.get('dimension_boundary_complete_reused') is True and index.get('manual_spawn_complete_reused') is True and index.get('occupied_update_complete') is True and index.get('warnings') == [] and index.get('jar') == pins['jar'], 'Do not reopen completed compact, raid-room reconnect, dimension, placement or occupied-update cases')
    jar = pins['jar']; target = delivery/jar['filename']
    require(target.stat().st_size == jar['bytes'] and sha256(target) == jar['sha256'], 'Exact unchanged beta.3 archive unavailable')
    report = {'verified': True, 'current_run': current, 'source': pins, 'jar': jar, 'original_build': pins['original_build'], 'validated_files': validated,
              'original_files_unchanged': True, 'scope': pins['scope']}
    (ROOT/'build/removal-reconnect-prior-reuse.json').write_text(json.dumps(report,indent=2)+'\n')
    print(json.dumps({'verified': True, 'preserved_files': len(validated), 'jar': jar, 'scope': pins['scope']},indent=2))


if __name__ == '__main__': main()
