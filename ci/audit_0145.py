"""Hosted static comparison only. Do not launch either provider or redistribute it."""
import hashlib
import pathlib
import re
import subprocess
import tempfile
import tomllib
import zipfile

CLASSES = {
    'worldgen.RaidDenFeature': ['place'],
    'worldgen.RaidDenFeatureIgnoreSky': ['place'],
    'worldgen.RaidCrystalSpawner': ['spawn', 'spawnInChunk', 'spawnIgnoringSky', 'createBlockState'],
    'data.raid.RaidTier': ['updateRandom', 'getWeight', 'getWeightedRandom'],
    'data.dimension.RaidRegion': ['placeStructure', 'startPlacement', 'tick', 'isPlacing'],
    'blocks.entity.RaidCrystalBlockEntity': ['isIdle', 'isInProgress', 'getUuid', 'getBoss', 'getTier'],
    'commands.RaidDenCommands': ['register', 'spawnDen', 'createDen', 'setDen'],
    'config.RaidConfig': ['can_break', 'dimension_spawn_rate', 'enable_spawning', 'dimension_tier_weights']
}


def inspect(jar, cls, methods):
    name = 'com.necro.raid.dens.common.' + cls
    out = subprocess.run(['javap', '-classpath', str(jar), '-p', '-c', '-s', name],
                         text=True, capture_output=True)
    if out.returncode:
        if 'class not found' in out.stderr and cls.startswith('worldgen.'):
            print(cls, 'absent')
            return
        raise RuntimeError(out.stderr)
    print(cls)
    for block in re.split(r'\n(?=  \S)', out.stdout):
        lines = block.splitlines()
        if not lines or not any(re.search(r'\b'+method+r'[(;]', lines[0]) for method in methods):
            continue
        print(lines[0].strip())
        for line in lines[1:]:
            if 'descriptor:' in line or any(key in line for key in
                    ['.CONFIG:', '.setBlock:', 'RaidCrystalSpawner.', 'RaidConfig.', 'getWeightedRandom:']):
                print(' ', line.strip())


def compare(root, project, file, label, version):
    jar = root / (file + '.jar')
    urls = [f'https://cursemaven.com/curse/maven/{project}/{file}/{project}-{file}.jar',
            f'https://edge.forgecdn.net/files/{file[:-3]}/{int(file[-3:])}/{label}-neoforge-{version}-1.21.1.jar']
    for url in urls:
        if not subprocess.call(['curl', '-fsSL', '--max-time', '45', '--retry', '1', '-o', str(jar), url]) and zipfile.is_zipfile(jar):
            break
    else:
        raise RuntimeError('No verified archive for ' + file)
    print(file, jar.stat().st_size, hashlib.sha256(jar.read_bytes()).hexdigest())
    with zipfile.ZipFile(jar) as z:
        toml = tomllib.loads(z.read('META-INF/neoforge.mods.toml').decode())
        for mod in toml['mods']:
            print(mod['modId'], mod['version'])
        for dep in toml.get('dependencies', {}).get(label, []):
            print('dependency', dep['modId'], dep.get('versionRange'), dep.get('type'))
    if label == 'cobblemonraiddens':
        for cls, methods in CLASSES.items():
            inspect(jar, cls, methods)


with tempfile.TemporaryDirectory() as tmp:
    for file_id, v in [('10110130', '0.14.5'), ('9523022', '0.14.2')]:
        compare(pathlib.Path(tmp), 'cobblemonraiddens-1349231', file_id, 'cobblemonraiddens', v)
    compare(pathlib.Path(tmp), 'asymmetric-battles-api-1717490', '10107731', 'asymmetricbattles', '1.5.5')
