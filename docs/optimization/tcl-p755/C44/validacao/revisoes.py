"""Relaciona os ensaios à árvore validada e ao controle C43."""
from pathlib import Path

BASE = '3831161c7576073fc2da7b031e07a04524e1e1ed'
RUNS = {
    "primeira": ("b5c91c7b5ada6c5aa36a836fab369d7f42c3cc41", "02906b16c0dd2b481f222332d517cbc1ab51c4f9", 52315745007),
}


def revisions(folder):
    folder=Path(folder)
    tree,commit,run=RUNS[folder.name]
    trees={(item/"tree.txt").read_text().strip() for item in folder.glob("tcl-repair-*") if item.is_dir()}
    if trees != {tree}:
        raise ValueError(trees)
    return tree,commit,run
