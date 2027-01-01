"""Makes the Kist logo (a chest with a gold £ plate) as SVG and Android vector drawables.
Run from the repo root: python3 tools/make_icons.py"""
import re, os

src = open('tools/pound.txt').read().strip()
POUND = src


def rr(x, y, w, h, r):
    return (f"M{x+r},{y}h{w-2*r}a{r},{r} 0 0 1 {r},{r}v{h-2*r}a{r},{r} 0 0 1 -{r},{r}"
            f"h-{w-2*r}a{r},{r} 0 0 1 -{r},-{r}v-{h-2*r}a{r},{r} 0 0 1 {r},-{r}z")


LID = "M132,232 V206 C132,166 178,140 256,140 C334,140 380,166 380,206 V232 Z"
BODY = rr(132, 244, 248, 134, 24)
SEAM = rr(132, 228, 248, 20, 6)
S1 = "M170,142h20v236h-20z"
S2 = "M322,142h20v236h-20z"
PLATE = rr(216, 206, 80, 92, 18)
SC = 1.14
UP_ALL = -24.24   # chest + colour bars, centred
UP_CHEST = -3.14  # chest alone, centred
GRADS = {'gl': ('#FFE3A0', '#FFB83D', 140, 232), 'gb': ('#FFC95A', '#F09A16', 244, 378), 'gp': ('#FFE3A0', '#FFB83D', 199, 317)}
BARS = [("M150,430 H206", "#4FD8A8"), ("M226,430 H286", "#FFB547"), ("M306,430 H362", "#FF7A6B")]


def svg_icon(rounded=True):
    defs = ('<defs><linearGradient id="bg" x1="0" y1="0" x2="1" y2="1"><stop offset="0" stop-color="#2D2470"/><stop offset="1" stop-color="#121533"/></linearGradient>'
            '<radialGradient id="glow" cx="0.5" cy="0.5" r="0.5"><stop offset="0" stop-color="#FFB547" stop-opacity=".35"/><stop offset="1" stop-color="#FFB547" stop-opacity="0"/></radialGradient>'
            + ''.join(f'<linearGradient id="{k}" x1="0" y1="{a}" x2="0" y2="{b}" gradientUnits="userSpaceOnUse"><stop offset="0" stop-color="{c1}"/><stop offset="1" stop-color="{c2}"/></linearGradient>' for k, (c1, c2, a, b) in GRADS.items())
            + '</defs>')
    chest = (f'<g transform="translate(256 258) scale({SC}) translate(-256 -258)">'
             f'<path d="{LID}" fill="url(#gl)"/><path d="{BODY}" fill="url(#gb)"/><path d="{SEAM}" fill="#1B1F3B" fill-opacity=".9"/>'
             f'<path d="{S1}" fill="#C9780A" fill-opacity=".55"/><path d="{S2}" fill="#C9780A" fill-opacity=".55"/><path d="{PLATE}" fill="#1B1F3B"/>'
             f'<g transform="translate(256 252) scale(0.46) translate(-256 -258)"><path d="{POUND}" fill="url(#gp)"/></g></g>')
    bars = '<g fill="none" stroke-width="14" stroke-linecap="round">' + ''.join(f'<path d="{d}" stroke="{c}"/>' for d, c in BARS) + '</g>'
    return (f'<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 512 512" role="img" aria-label="Kist">\n{defs}\n'
            f'<rect width="512" height="512" rx="{116 if rounded else 0}" fill="url(#bg)"/>\n<circle cx="256" cy="256" r="210" fill="url(#glow)"/>\n<g transform="translate(0 {UP_ALL})">{bars}\n{chest}</g>\n</svg>\n')


def agrad(k):
    c1, c2, a, b = GRADS[k]
    return (f'<aapt:attr name="android:fillColor"><gradient android:type="linear" android:startX="256" android:startY="{a}" '
            f'android:endX="256" android:endY="{b}" android:startColor="{c1}" android:endColor="{c2}"/></aapt:attr>')


def pound_group(fill_xml):
    return (f'<group android:translateX="256" android:translateY="252"><group android:scaleX="0.46" android:scaleY="0.46">'
            f'<group android:translateX="-256" android:translateY="-258">{fill_xml}</group></group></group>')


def achest(mono=False):
    if mono:
        body = f'<path android:fillColor="#FFFFFFFF" android:fillType="evenOdd" android:pathData="{LID} {BODY} {PLATE}"/>'
        return body + pound_group(f'<path android:fillColor="#FFFFFFFF" android:pathData="{POUND}"/>')
    def solid(d, c, a=None):
        return f'<path android:fillColor="{c}"' + (f' android:fillAlpha="{a}"' if a else '') + f' android:pathData="{d}"/>'
    def grad(d, k):
        return f'<path android:pathData="{d}">{agrad(k)}</path>'
    body = (grad(LID, 'gl') + grad(BODY, 'gb') + solid(SEAM, '#1B1F3B', '0.9') + solid(S1, '#C9780A', '0.55')
            + solid(S2, '#C9780A', '0.55') + solid(PLATE, '#1B1F3B'))
    return body + pound_group(f'<path android:pathData="{POUND}">{agrad("gp")}</path>')


def wrap(inner, scale, py=258):
    return f'<group android:scaleX="{scale}" android:scaleY="{scale}" android:pivotX="256" android:pivotY="{py}">{inner}</group>'


def shift(inner, dy):
    return f'<group android:translateY="{dy}">{inner}</group>'


ABARS = ''.join(f'<path android:strokeColor="{c}" android:strokeWidth="14" android:strokeLineCap="round" android:pathData="{d}"/>' for d, c in BARS)
HEAD = ('<vector xmlns:android="http://schemas.android.com/apk/res/android" xmlns:aapt="http://schemas.android.com/aapt" '
        'android:width="{w}dp" android:height="{w}dp" android:viewportWidth="512" android:viewportHeight="512">\n')
R = 'app/src/main/res/drawable/'
open('icon.svg', 'w').write(svg_icon())
open('brand-logo.svg', 'w').write(svg_icon())
open(R + 'ic_launcher_foreground.xml', 'w').write(HEAD.format(w=108) + wrap(shift(ABARS + wrap(achest(), SC), UP_ALL), 0.74, 256) + '\n</vector>\n')
open(R + 'ic_launcher_monochrome.xml', 'w').write(HEAD.format(w=108) + wrap(shift(wrap(achest(True), SC), UP_CHEST), 0.74, 256) + '\n</vector>\n')
open(R + 'budget_logo.xml', 'w').write(HEAD.format(w=48)
    + f'<path android:pathData="{rr(0, 0, 512, 512, 116)}"><aapt:attr name="android:fillColor"><gradient android:type="linear" android:startX="0" android:startY="0" '
      'android:endX="512" android:endY="512" android:startColor="#2D2470" android:endColor="#121533"/></aapt:attr></path>'
    + shift(ABARS + wrap(achest(), SC), UP_ALL) + '\n</vector>\n')
open(R + 'ic_notify.xml', 'w').write(HEAD.format(w=24).replace(' xmlns:aapt="http://schemas.android.com/aapt"', '') + wrap(shift(achest(True), UP_CHEST), 1.5, 256) + '\n</vector>\n')
print('icons written')
