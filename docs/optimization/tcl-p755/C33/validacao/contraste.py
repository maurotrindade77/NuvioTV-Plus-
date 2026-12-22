"""Lê pixels originais do mesmo teste em dois APKs. Requer Pillow."""
from collections import Counter
import hashlib
import json
from pathlib import Path
import sys
from PIL import Image

def luminance(rgb):
    def linear(x):
        x /= 255.
        return x / 12.92 if x <= .04045 else ((x + .055) / 1.055)**2.4
    return sum(k*linear(v) for k,v in zip([.2126,.7152,.0722],rgb))

def measure(path):
    with Image.open(path) as im:
        if im.size != (1920,1080):
            raise ValueError(path)
        pix = im.convert('RGB')
        colors = Counter(pix.getpixel((x,y)) for x in range(920,1050) for y in range(515,565))
    # Fixed coordinates inside the label, away from the outline, icon, progress bar and shadow.
    (bg,bg_count),(fg,fg_count) = colors.most_common(2)
    if bg_count<3250 or fg_count<100:
        raise ValueError("Insufficient flat interior pixels")
    low,high = sorted([luminance(fg),luminance(bg)])
    return dict(sha256=hashlib.sha256(path.read_bytes()).hexdigest(),background=bg,text=fg,
                background_pixels=bg_count,text_pixels=fg_count,ratio=round((high+.05)/(low+.05),4))
if __name__=='__main__':
    old,new=map(Path,sys.argv[1:])
    result = dict(C32=measure(old),C33=measure(new))
    print(json.dumps(result,indent=2))
    if result["C33"]["ratio"] < 4.5:
        raise ValueError("Label contrast")
