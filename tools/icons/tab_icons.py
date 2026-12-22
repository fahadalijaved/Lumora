"""Lumora's tab icons, drawn from numbers (2026-12-22): one 24-unit grid, one 2-unit round line, soft
corners. At rest an icon is its line; selected it is the same shape, solid, with its detail cut out.

    python3 tools/icons/tab_icons.py            writes app/src/main/res/drawable/ic_lumora_tab_*.xml
    python3 tools/icons/tab_icons.py out.svg    a sheet of all of them, to look at
"""
import math
import pathlib
import sys
def f(v):
    s=f"{v:.3f}".rstrip('0').rstrip('.')
    return '0' if s in('-0','') else s
def roundpoly(pts, r):
    """Polygon (clockwise) with every corner rounded by r (or a per-corner list), as lines and arcs."""
    n=len(pts); rs=r if isinstance(r,(list,tuple)) else [r]*n; out=[]
    for i in range(n):
        p0,p1,p2=pts[i-1],pts[i],pts[(i+1)%n]
        a=(p0[0]-p1[0],p0[1]-p1[1]); b=(p2[0]-p1[0],p2[1]-p1[1])
        la,lb=math.hypot(*a),math.hypot(*b); a=(a[0]/la,a[1]/la); b=(b[0]/lb,b[1]/lb)
        ang=math.acos(max(-1,min(1,a[0]*b[0]+a[1]*b[1]))); t=rs[i]/math.tan(ang/2)
        s=(p1[0]+a[0]*t,p1[1]+a[1]*t); e=(p1[0]+b[0]*t,p1[1]+b[1]*t)
        out.append(('M' if i==0 else 'L')+f"{f(s[0])},{f(s[1])}")
        out.append(f"A{f(rs[i])},{f(rs[i])} 0 0 1 {f(e[0])},{f(e[1])}")
    return ' '.join(out)+' Z'
def rr(x0,y0,x1,y1,r): return roundpoly([(x0,y0),(x1,y0),(x1,y1),(x0,y1)],r)
def capsule(x1,y1,x2,y2,w):
    r=w/2; d=math.hypot(x2-x1,y2-y1); nx,ny=-(y2-y1)/d*r,(x2-x1)/d*r
    return (f"M{f(x1+nx)},{f(y1+ny)} A{f(r)},{f(r)} 0 0 1 {f(x1-nx)},{f(y1-ny)} L{f(x2-nx)},{f(y2-ny)} "
            f"A{f(r)},{f(r)} 0 0 1 {f(x2+nx)},{f(y2+ny)} Z")
def circle(cx,cy,r): return f"M{f(cx-r)},{f(cy)} A{f(r)},{f(r)} 0 1 1 {f(cx+r)},{f(cy)} A{f(r)},{f(r)} 0 1 1 {f(cx-r)},{f(cy)} Z"
def arc(cx,cy,r,a0,a1):
    p=lambda a:(cx+r*math.cos(math.radians(a)),cy+r*math.sin(math.radians(a)))
    s,e=p(a0),p(a1); return f"M{f(s[0])},{f(s[1])} A{f(r)},{f(r)} 0 0 1 {f(e[0])},{f(e[1])}"
L=lambda d,w=2.0: dict(d=d,stroke=w)           # a round line
S=lambda d,w=0.0: dict(d=d,fill=True,stroke=w)  # solid (even-odd), its edges softened by a thin round stroke
# House: apex, eaves, foot. Same skeleton for the line (r) and the solid (one unit out).
def house(o):
    # offset polygon by o: roof slopes and walls move out by o
    ax,ay,ex,ey,by=12,2.55,3.7,9.55,20.7
    m=(ey-ay)/(12-ex); k=math.sqrt(1+m*m)
    return [(12,ay-o*k),(24-ex+o, ay-o*k+m*(12-ex+o)),(24-ex+o,by+o),(ex-o,by+o),(ex-o,ay-o*k+m*(12-ex+o))]
soft=0.7
icons={}
icons['home']=([L(roundpoly(house(0),[2.6,3.2,4.2,4.2,3.2])),L("M9.3,16.3 H14.7")],
               [S(roundpoly(house(1),[3.6,4.2,5.2,5.2,4.2])+' '+capsule(9.3,16.3,14.7,16.3,2))])
c=12
icons['live']=([S(circle(c,c,2.3)),L(arc(c,c,5.7,-48,48)),L(arc(c,c,5.7,132,228)),L(arc(c,c,9.6,-48,48)),L(arc(c,c,9.6,132,228))],
               [S(circle(c,c,3.3)),L(arc(c,c,6.0,-49,49),2.5),L(arc(c,c,6.0,131,229),2.5),L(arc(c,c,9.7,-49,49),2.5),L(arc(c,c,9.7,131,229),2.5)])
def movies_solid():
    h=soft/2; x0,x1,y0,y1=2.4+h,21.6-h,2.4+h,21.6-h; R=5.5-h; g=0.95+h; ty=9.3
    lean=-0.36; dx=(ty-g-y0)
    def x(at,y): return at+lean*(y-y0)
    q=g*math.sqrt(1+lean*lean); s1,s2=9.5,14.5; b=ty-g
    a=f"M{f(x0)},{f(b)} V{f(y0+R)} A{f(R)},{f(R)} 0 0 1 {f(x0+R)},{f(y0)} H{f(x(s1-q,y0))} L{f(x(s1-q,b))},{f(b)} Z"
    m=f"M{f(x(s1+q,y0))},{f(y0)} H{f(x(s2-q,y0))} L{f(x(s2-q,b))},{f(b)} H{f(x(s1+q,b))} Z"
    z=f"M{f(x(s2+q,y0))},{f(y0)} H{f(x1-R)} A{f(R)},{f(R)} 0 0 1 {f(x1)},{f(y0+R)} V{f(b)} H{f(x(s2+q,b))} Z"
    t=ty+g
    lo=f"M{f(x0)},{f(t)} H{f(x1)} V{f(y1-R)} A{f(R)},{f(R)} 0 0 1 {f(x1-R)},{f(y1)} H{f(x0+R)} A{f(R)},{f(R)} 0 0 1 {f(x0)},{f(y1-R)} Z"
    return ' '.join([a,m,z,lo])
icons['movie']=([L(rr(3.4,3.4,20.6,20.6,4.5)),L("M3.4,9.3 H20.6"),L("M9.5,3.4 L7.4,9.3"),L("M14.5,3.4 L12.4,9.3")],
                [S(movies_solid(),soft)])
icons['series']=([L(rr(2.6,3.9,21.4,16.9,4.2)),L("M7,12.7 H11"),L("M8.4,20.7 H15.6")],
                 [S(rr(1.6,2.9,22.4,17.9,5.2)+' '+capsule(7,12.7,11,12.7,2)),L("M8.4,20.7 H15.6")])
tri=lambda cx,cy,s,r: roundpoly([(cx-s*0.5,cy-s*0.62),(cx+s*0.62,cy),(cx-s*0.5,cy+s*0.62)],r)
def tri_hole(cx,cy,s,r): return tri(cx,cy,s,r)
icons['library']=([L(rr(3.2,10.2,20.8,20.8,3.8)),L("M5.9,7 H18.1"),L("M8.6,3.9 H15.4"),S(tri(11.9,15.5,3.4,0.5),0.8)],
                  [S(rr(2.2,9.2,21.8,21.8,4.8)+' '+tri(11.9,15.5,4.8,0.7)),L("M5.9,7 H18.1"),L("M8.6,3.9 H15.4")])
icons['search']=([L(circle(10.7,10.7,7.1)),L("M15.9,15.9 L20.7,20.7")],
                 [L(circle(10.7,10.7,6.9),2.9),L("M15.9,15.9 L20.4,20.4",3.1)])


WHAT = {
    'home': ("Home", "a soft-roofed house with a light at the door"),
    'live': ("Live TV", "a signal going out"),
    'movie': ("Movies", "a clapperboard"),
    'series': ("Series", "a screen part-way through an episode"),
    'library': ("Library", "a shelf of titles, the front one ready to play"),
    'search': ("Search", "a magnifier"),
}


def xml(name, on):
    label, what = WHAT[name]
    out = ['<?xml version="1.0" encoding="utf-8"?>',
           f"<!-- Lumora's own {label} tab icon ({'selected: solid' if on else 'at rest: its line'}): {what}. "
           "Drawn by tools/icons/tab_icons.py; the bar tints it. -->",
           '<vector xmlns:android="http://schemas.android.com/apk/res/android"',
           '    android:width="24dp"', '    android:height="24dp"',
           '    android:viewportWidth="24"', '    android:viewportHeight="24">']
    for p in icons[name][1 if on else 0]:
        a = []
        if p.get('fill'):
            a += ['android:fillColor="@android:color/white"', 'android:fillType="evenOdd"']
        if p['stroke']:
            a += ['android:strokeColor="@android:color/white"', f'android:strokeWidth="{f(p["stroke"])}"',
                  'android:strokeLineCap="round"', 'android:strokeLineJoin="round"']
        a.append(f'android:pathData="{p["d"]}"')
        out.append('    <path\n        ' + '\n        '.join(a) + ' />')
    return '\n'.join(out + ['</vector>', ''])


def svg(parts, color):
    o = ''
    for p in parts:
        fill = color if p.get('fill') else 'none'
        st = (f' stroke="{color}" stroke-width="{p["stroke"]}" stroke-linecap="round" stroke-linejoin="round"'
              if p['stroke'] else '')
        o += f'<path d="{p["d"]}" fill="{fill}" fill-rule="evenodd"{st}/>'
    return o


def sheet():
    out = ''
    for i, n in enumerate(WHAT):
        for j, parts in enumerate(icons[n]):
            out += f'<g transform="translate({i * 150 + 15},{j * 150 + 15}) scale(5)">{svg(parts, "#fff")}</g>'
            out += f'<g transform="translate({i * 150 + 15},{310 + j * 70}) scale(2.25)">{svg(parts, "#fff")}</g>'
    return ('<svg xmlns="http://www.w3.org/2000/svg" width="900" height="450">'
            f'<rect width="100%" height="100%" fill="#1b1714"/>{out}</svg>')


if __name__ == '__main__':
    if len(sys.argv) > 1:
        pathlib.Path(sys.argv[1]).write_text(sheet())
    else:
        res = pathlib.Path(__file__).resolve().parents[2] / 'app/src/main/res/drawable'
        for n in WHAT:
            (res / f'ic_lumora_tab_{n}.xml').write_text(xml(n, False))
            (res / f'ic_lumora_tab_{n}_filled.xml').write_text(xml(n, True))
