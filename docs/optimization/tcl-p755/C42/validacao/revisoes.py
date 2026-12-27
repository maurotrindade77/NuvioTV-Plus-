"""Relaciona os ensaios à árvore validada e ao controle C41."""
from pathlib import Path

BASE = '80cccdcc1cb17b420ff0b27d84edd863d68eb6fe'
RUNS = {
    "auditoria": ("7286259c95ebc30a2d7cecfaf0a34fb7247f41bc", "cfb47d074836a6b1ab1bf3889aa79bcfdc61b4a3", 52157600882),
    "primeira": ("e1890ade28f7ff0351a04054acae9454d3c8bb0e", "bc1b4c90c18fddd52c3de1092c97f201c889059b", 52151954714),
    "segunda": ("bde3d3d690f9e40547ce70e3a496ee3101ecfdd1", "cab59778dee261a89ede6548b6aa988232d5f3eb", 52154125848),
}


def revisions(folder):
    folder=Path(folder)
    tree,commit,run=RUNS[folder.name]
    trees={(item/"tree.txt").read_text().strip() for item in folder.glob("tcl-repair-*") if item.is_dir()}
    if trees != {tree}:
        raise ValueError(trees)
    return tree,commit,run
