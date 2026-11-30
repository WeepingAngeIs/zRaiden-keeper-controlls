"""Hosted-only artifact checks; does not build or rewrite the product JAR."""
from pathlib import Path
import hashlib
import json
import zipfile

root = Path(__file__).resolve().parents[1]
products = [p for p in (root / 'build/libs').glob('*.jar') if not p.name.endswith('-sources.jar')]
assert len(products) == 1, products
jar = products[0]
provenance = json.loads((root / 'docs/preset-provenance.json').read_text())
with zipfile.ZipFile(jar) as z:
    names = z.namelist()
    assert len(names) == len(set(names)), 'Duplicate ZIP entries'
    assert not z.testzip(), 'Corrupt ZIP entry'
    assert 'META-INF/neoforge.mods.toml' in names
    assert 'LICENSE' in names
    assert not any('/gametest/' in n or '/visualtest/' in n or '/verification/' in n or n.endswith('KeeperGameTests.class') for n in names), 'Tests leaked into product'
    assert not any(n.startswith(('com/necro/', 'com/cobblemon/', 'tschipp/')) for n in names), 'Upstream mod code bundled'
    assert not any('/worldgen/' in n or '/biome_modifier/' in n for n in names), 'Unexpected second generator data'
    for source in provenance['sources']:
        prefix = f"presets/unyielding-{source['pack_version']}/"
        for entry in source['files']:
            data = z.read(prefix + entry['path'])
            assert hashlib.sha256(data).hexdigest() == entry['sha256'], entry
            assert len(data) == entry['bytes'], entry
print(json.dumps({'artifact':jar.name,'bytes':jar.stat().st_size,
                  'sha256':hashlib.sha256(jar.read_bytes()).hexdigest(),
                  'reference_files_verified':sum(len(s['files']) for s in provenance['sources']),
                  'no_upstream_classes_bundled':True,'no_second_generator_data':True}, indent=2))
