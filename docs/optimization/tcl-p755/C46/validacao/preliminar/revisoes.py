"""Relaciona os ensaios à árvore validada e ao controle C45."""
from pathlib import Path

BASE = '5e500b72d2dc09b9135b8705de99d70b6ba0fff7'
RUNS = {
    "primeira": ("ad2b2e1aa0aaf4411ffb5f7d21e84502f3d24a60", "b1b4343f5fa2969c4d97f3a25a5c6bbaace5d184", 52411202639),
}


def revisions(folder):
    folder=Path(folder)
    tree,commit,run=RUNS[folder.name]
    trees={(item/"tree.txt").read_text().strip() for item in folder.glob("tcl-repair-*") if item.is_dir()}
    if trees != {tree}:
        raise ValueError(trees)
    return tree,commit,run
