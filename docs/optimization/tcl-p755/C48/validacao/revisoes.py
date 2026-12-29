BASE='460574a0431c7ee7d79cec2e2cb649e9f1af76cd'
RUNS={'52568839362': ('39e4118790ac2005eefa918fd7f5364d0731404e', 'f8d96cacf82044367dde865fab3003c773d3b695', 52568839362)}
from pathlib import Path
def revisions(folder):
    folder=Path(folder)
    tree,commit,run=RUNS[folder.name]
    trees={(item/"tree.txt").read_text().strip() for item in folder.glob("tcl-repair-*") if item.is_dir()}
    if trees != {tree}:
        raise ValueError(trees)
    return tree,commit,run
