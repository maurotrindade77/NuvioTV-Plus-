"""Relaciona os ensaios à árvore validada e ao controle C42."""
from pathlib import Path

BASE = '29fac4b50d69e1940efb59d77d3d581cc9235753'
RUNS = {
    "primeira": ("97d0dd07978da2968e75b303ab82ad4aa637d22d", "3831161c7576073fc2da7b031e07a04524e1e1ed", 52195555949),
}


def revisions(folder):
    folder=Path(folder)
    tree,commit,run=RUNS[folder.name]
    trees={(item/"tree.txt").read_text().strip() for item in folder.glob("tcl-repair-*") if item.is_dir()}
    if trees != {tree}:
        raise ValueError(trees)
    return tree,commit,run
