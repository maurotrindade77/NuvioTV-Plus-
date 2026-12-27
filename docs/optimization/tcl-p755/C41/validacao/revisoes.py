"""Relaciona os ensaios à árvore validada e ao controle C40."""
from pathlib import Path

BASE = 'c5101ec5405fea6d6cb7f1e4f5c04f574ca1e66f'
CANDIDATE = '80cccdcc1cb17b420ff0b27d84edd863d68eb6fe'
TREE = '26ee70cdc67ae720c223aad069cab1bcb4ffb82f'
ROUNDS = {'primeira': 52124352227}


def revisions(folder):
    folder = Path(folder)
    trees = {(item/'tree.txt').read_text().strip() for item in folder.glob('tcl-repair-*') if item.is_dir()}
    if trees != {TREE}:
        raise ValueError(trees)
    return TREE, CANDIDATE, ROUNDS[folder.name]
