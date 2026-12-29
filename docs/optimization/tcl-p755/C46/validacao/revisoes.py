"""Relaciona os ensaios à árvore validada e ao controle C45."""
from pathlib import Path

BASE = '5e500b72d2dc09b9135b8705de99d70b6ba0fff7'
RUNS = {
    "primeira": ("2716bb452fb1180258802fdbb681c4b7d9d880fe", "91d8d823ab1ed9ff82aaf10fa9abd8ff2929ea10", 52416296400),
}


def revisions(folder):
    folder=Path(folder)
    tree,commit,run=RUNS[folder.name]
    trees={(item/"tree.txt").read_text().strip() for item in folder.glob("tcl-repair-*") if item.is_dir()}
    if trees != {tree}:
        raise ValueError(trees)
    return tree,commit,run
