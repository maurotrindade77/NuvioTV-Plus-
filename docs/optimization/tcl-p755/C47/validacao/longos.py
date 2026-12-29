"""Extrai métricas de longa duração sem exportar os logs brutos do dispositivo."""
from pathlib import Path
import json, re, sys

lab = Path(sys.argv[1])
revisions = {
    'C46': '91d8d823ab1ed9ff82aaf10fa9abd8ff2929ea10',
    'C47': '460574a0431c7ee7d79cec2e2cb649e9f1af76cd',
}

def getrow(name, version):
    folder = lab / ('tcl-' + name) / name
    assert (folder / 'revision.txt').read_text().strip() == revisions[version]
    return folder

def numbers(line, keys):
    fields = dict(re.findall(r'(\w+)=(\d+)', line))
    return {key: int(fields[key]) for key in keys.split()}

data = {}
for label in 'AC':
    version = 'C46' if label == 'A' else 'C47'
    name = 'film-' + label
    folder = getrow(name, version) / 'full'
    assert 'OK (1 test)' in (folder / 'instrument.txt').read_text()
    lines = (folder / 'observations.txt').read_text().splitlines()
    end, = [s for s in lines if 'passed=' + name + '-full ' in s]
    last = next(s for s in reversed(lines) if 'cumulativeDrops=' in s)
    data[name] = dict(version=version, **numbers(end, 'elapsed playing advance frames audio position served commands'),
                      **numbers(last, 't cumulativeDrops attempts pssKiB'))
for label in 'ABCD':
    version = 'C46' if label in 'AB' else 'C47'
    name = 'hour-' + label
    lines = (getrow(name, version) / 'observations.txt').read_text().splitlines()
    end, = [s for s in lines if 'mode=hour' in s and ' end elapsed=' in s]
    data[name] = dict(version=version, **numbers(end, 'elapsed hits interruptedMs'))
print(json.dumps(data, indent=2))
