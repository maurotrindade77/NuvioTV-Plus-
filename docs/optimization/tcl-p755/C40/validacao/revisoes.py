"""Relaciona as duas séries à única árvore validada e ao controle C39."""
from pathlib import Path

BASE = 'bd609d8cc970304ce75b6251cec6d2c83e49e3d4'
CANDIDATE = 'c5101ec5405fea6d6cb7f1e4f5c04f574ca1e66f'
TREE = 'bece6c3e6dc5cefe0ec7d8f5d9f51c25a4120608'
ROUNDS = {'primeira': 52048752325, 'segunda': 52056010042}


def revisions(folder):
    folder = Path(folder)
    trees = {(item/'tree.txt').read_text().strip() for item in folder.glob('tcl-repair-*') if item.is_dir()}
    if trees != {TREE}:
        raise ValueError(trees)
    return TREE, CANDIDATE, ROUNDS[folder.name]
