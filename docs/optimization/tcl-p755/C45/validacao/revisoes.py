"""Relaciona os ensaios à árvore validada e ao controle C44."""
from pathlib import Path

BASE = '02906b16c0dd2b481f222332d517cbc1ab51c4f9'
RUNS = {
    "primeira": ("080b2e3cc82a98853fc87f01dcc3f0de7a684f5b", "5e500b72d2dc09b9135b8705de99d70b6ba0fff7", 52361695814),
}


def revisions(folder):
    folder=Path(folder)
    tree,commit,run=RUNS[folder.name]
    trees={(item/"tree.txt").read_text().strip() for item in folder.glob("tcl-repair-*") if item.is_dir()}
    if trees != {tree}:
        raise ValueError(trees)
    return tree,commit,run
