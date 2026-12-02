"""Seed only the owned fresh hosted headless fixture, with synthetic policy."""
import json
import os
from pathlib import Path
from collect_live_evidence import read, require

ROOT = Path(__file__).resolve().parents[1]


def main():
    require(os.environ.get('GITHUB_ACTIONS') == 'true' and os.environ.get('RUNNER_ENVIRONMENT') == 'github-hosted', 'Standard hosted fixture only')
    require(os.environ.get('GITHUB_REPOSITORY') == 'WeepingAngeIs/zRaiden-keeper-controlls'
            and os.environ.get('GITHUB_REF') == 'refs/heads/work/raid-den-keeper-controls', 'Existing authorized branch only')
    reuse = read(ROOT/'build/dimension-prior-reuse.json')
    require(reuse.get('verified') is True and reuse.get('current_run',{}).get('commit') == os.environ['GITHUB_SHA']
            and reuse.get('current_run',{}).get('run_id') == os.environ['GITHUB_RUN_ID'], 'Reuse must be verified before seeding')
    game = ROOT/'run-gametest'
    require(not game.exists() or not any(game.iterdir()), 'Refusing to reuse an existing game directory or player/world state')
    target = game/'config/cobblemonraiddens/common.json5'; target.parent.mkdir(parents=True,exist_ok=True)
    controls = {'enable_spawning':False,'can_break':False,'dimension_spawn_rate':{'raidkeeper_tests:noise_probe':0}}
    target.write_text(json.dumps(controls,indent=2)+'\n')
    (game/'eula.txt').write_text('eula=true\n')
    (game/'server.properties').write_text('server-ip=127.0.0.1\nop-permission-level=2\n')
    evidence = ROOT/'build/dimension-evidence'; evidence.mkdir(parents=True,exist_ok=True)
    source = {'scope':'synthetic-dimension-boundary','preset_imported':False,'rendered_client':False,
              'reference':'Inline owned synthetic policy in ci/dimension_fixture.py; other settings use native defaults from the exact approved dependency archives.',
              'explicit_startup_controls':controls,'tested_policy':'Packaged Keeper apply publishes global generation=true in both modes; only raidkeeper_tests:noise_probe rate changes 1 to 0. Existing controls and tier weights are retained.',
              'entry_point':'Native ServerChunkCache/ChunkMap FULL-chunk requests and existing biome decoration, not a direct Feature.place call.',
              'screenshot':'No screenshot for this headless check. Prior real-client originals are preserved with their actual scope.',
              'repository':os.environ['GITHUB_REPOSITORY'],'run_id':os.environ['GITHUB_RUN_ID'],'commit':os.environ['GITHUB_SHA']}
    (evidence/'fixture-source.json').write_text(json.dumps(source,indent=2)+'\n')
    print('Fresh synthetic dimension-policy fixture seeded; no archived/private preset imported.')


if __name__ == '__main__': main()
