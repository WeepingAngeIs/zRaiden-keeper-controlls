"""Match the hosted binary audit, runtime identities and original in-game evidence."""
import hashlib
import json
import os
from pathlib import Path
import sys
import tomllib
import zipfile

def sha(path):
    return hashlib.sha256(path.read_bytes()).hexdigest()


def check(condition, reason):
    if not condition:
        raise RuntimeError(reason)


check(os.environ['GITHUB_ACTIONS'] == 'true', 'Hosted only')
jar = Path(os.environ['KEEPER_PACKAGED_JAR'])
digest = os.environ['KEEPER_PACKAGED_SHA256']
check(jar.name == 'Raid-Den-Keeper-Controls-1.21.1-neoforge-0.1.0-beta.4.jar' and sha(jar) == digest, 'Candidate mismatch')
with zipfile.ZipFile(jar) as archive:
    meta = tomllib.loads(archive.read('META-INF/neoforge.mods.toml').decode())
    check(meta['mods'][0]['version'] == '0.1.0-beta.4', 'Unexpected release')
    check(not any('test/' in n or 'verification/' in n or n.endswith('.jar') for n in archive.namelist()), 'Unexpected test or nested archive')
    ranges = {d['modId']: d['versionRange'] for d in meta['dependencies']['raidkeeper']}
    check(ranges == dict(minecraft='[1.21.1]', neoforge='[21.1.249]', cobblemon='[1.8.4+1.21.1]',
                         cobblemonraiddens='[0.14.5+1.21.1]', cloth_config='[15.0.140,16)'), 'Unexpected mod metadata')
providers = {
    'cobblemon': '89306baca7b4332fc4dcc448507b45ca0133254c70f77990a63c500ed9a7b863',
    'cobblemonraiddens': '727ef6f46f9fa468f5c817c67163826516c92b84f2eb4ebd3128a928b82d2992',
    'asymmetricbattles': '9a369734efb8cb1326ea9ca3ddfbca7a5134cc1415ac341a86f9fe07be3d42c7'
}
deps = Path('build/reports/dependencies.sha256').read_text()
check(all(value in deps for value in providers.values()), 'Dependencies differ from approved pins')
run = os.environ['GITHUB_RUN_ID']
commit = os.environ['GITHUB_SHA']
summary = dict(run=run, commit=commit, file=jar.name, bytes=jar.stat().st_size, sha256=digest, requires=ranges,
               provider_sha256=providers, audit_run='48623839557', runtime_verified=False)
if sys.argv[1] == 'results':
    root = Path('build/ui-evidence')
    for key in ('launch-result', 'server-results', 'client-results'):
        result = json.loads((root / (key+'.json')).read_text())
        check(result['passed'] and result['run_id'] == run and result['commit'] == commit and result['product_sha256'] == digest, key)
        if key == 'launch-result':
            continue
        identity = result['runtime_identity']
        check(identity['verified'] and identity['packaged_jar']['sha256'] == digest, 'Runtime provenance')
        check(all(identity['loaded_mods'][mod]['sha256'] == value for mod,value in providers.items()), 'Provider changed')
        checks = [c['check'] for c in result['checks'] if c['status'] == 'passed']
        summary[key] = checks
        if key == 'server-results':
            check({'native_provider_policy', 'normal_save_persisted', 'normal_reload_preserved', 'native_dens_command'} <= set(checks), 'Server checks')
            summary['den'] = result['marks']['native_den']['den']
        else:
            check('native_den_visible' in checks and result['command_inputs'] == 2, 'Native chat input')
            frames = {}
            for capture in result['scenarios']:
                path = root / 'screenshots' / capture['screenshot']
                check(capture['client_connected'] and capture['sha256'] == sha(path) and path.read_bytes().startswith(b'\x89PNG\r\n\x1a\n'), 'Original connected frame')
                frames[path.name] = capture['sha256']
            check(len(frames) == 7 and 'ui-07-normal-native-den.png' in frames, 'Incomplete rendered evidence')
            summary['screenshots'] = frames
    summary['runtime_verified'] = True
else:
    check(sys.argv[1] == 'archive', 'Unknown scope')
Path('build/reports/provider-0145.json').write_text(json.dumps(summary, indent=2) + '\n')
print(json.dumps(summary, indent=2))
