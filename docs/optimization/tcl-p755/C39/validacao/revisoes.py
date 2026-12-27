"""Cada rodada usa uma única revisão do laboratório e o APK de controle C38."""
from pathlib import Path

BASE = '205a830a2f65d0028758b182fef3280198244458'
ROUNDS = {
    'c76fbb581af4d7ecfac2136a35dc09f65223636e': ('bd609d8cc970304ce75b6251cec6d2c83e49e3d4', 52027024756),
    '526702bc0d6d3106f6782513605b838763f5fe38': ('b27d18f646157665d4fd23ec7197a988c13797d9', 52030730675),
}
def revisions(folder):
    trees = {(item/'tree.txt').read_text().strip() for item in Path(folder).glob('tcl-repair-*') if item.is_dir()}
    tree, = trees
    candidate, workflow = ROUNDS[tree]
    return tree, candidate, workflow
