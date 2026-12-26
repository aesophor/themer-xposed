"""Give Google Sans Flex the line height of the phone's Roboto, so text isn't clipped in tight layouts.

Usage: make_font.py GoogleSansFlex.ttf Roboto-Regular.ttf out.ttf   (needs fonttools)
"""
import sys
from fontTools.ttLib import TTFont

src, ref, out = sys.argv[1:]
font = TTFont(src, recalcBBoxes=False, recalcTimestamp=False)
roboto = TTFont(ref, lazy=True)
scale = font["head"].unitsPerEm / roboto["head"].unitsPerEm
ascent = round(roboto["hhea"].ascent * scale)
descent = round(roboto["hhea"].descent * scale)
font["hhea"].ascent = font["OS/2"].sTypoAscender = ascent
font["hhea"].descent = font["OS/2"].sTypoDescender = descent
font["hhea"].lineGap = font["OS/2"].sTypoLineGap = 0
font.save(out)
print(f"{out}: ascent {ascent}, descent {descent}")
