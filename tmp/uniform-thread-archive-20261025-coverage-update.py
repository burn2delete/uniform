import json
from pathlib import Path

root = Path(__file__).parent
manifest = root / 'uniform-thread-archive-20261025-final.json'
data = json.loads(manifest.read_text())
data['coverageFollowup'] = json.loads((root / 'uniform-thread-archive-20261025-coverage.json').read_text())
manifest.write_text(json.dumps(data, indent=2, ensure_ascii=True) + '\n')
