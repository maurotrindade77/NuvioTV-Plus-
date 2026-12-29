BASE='91d8d823ab1ed9ff82aaf10fa9abd8ff2929ea10'
RUNS={'52507618180': ('bff1f2667334eebfaacc73c64d8ce5958129d546', '207f8ef3191b6bc7f336bc8c031e6dff5a5bf9ed', 52507618180)}
from pathlib import Path
def revisions(folder):
    folder=Path(folder)
    tree,commit,run=RUNS[folder.name]
    trees={(item/"tree.txt").read_text().strip() for item in folder.glob("tcl-repair-*") if item.is_dir()}
    if trees != {tree}:
        raise ValueError(trees)
    return tree,commit,run
