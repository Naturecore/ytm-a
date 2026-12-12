# Converts Lucide SVG icons into Kotlin path data for AppIcons (app/src/main/java/com/ytma/app/ui/Icons.kt).
# Usage: python3 scripts/lucide2kt.py <dir with lucide svgs> play pause skip-forward=Next ...
import sys, re, os, xml.etree.ElementTree as ET
src, names = sys.argv[1], sys.argv[2:]
def f(v): return float(v)
def arc_circle(cx, cy, rx, ry):
    return (f"M{cx-rx},{cy}a{rx},{ry} 0 1,0 {2*rx},0a{rx},{ry} 0 1,0 {-2*rx},0z")
def conv(el):
    tag = el.tag.split('}')[-1]; a = el.attrib
    if tag == 'path': return a['d']
    if tag == 'circle': return arc_circle(f(a['cx']), f(a['cy']), f(a['r']), f(a['r']))
    if tag == 'ellipse': return arc_circle(f(a['cx']), f(a['cy']), f(a['rx']), f(a['ry']))
    if tag == 'line': return f"M{a['x1']},{a['y1']}L{a['x2']},{a['y2']}"
    if tag in ('polyline', 'polygon'):
        pts = re.split(r'[\s,]+', a['points'].strip()); pairs = [f"{pts[i]},{pts[i+1]}" for i in range(0, len(pts), 2)]
        return 'M' + 'L'.join(pairs) + ('z' if tag == 'polygon' else '')
    if tag == 'rect':
        x, y, w, h = f(a.get('x', 0)), f(a.get('y', 0)), f(a['width']), f(a['height'])
        r = f(a.get('rx', a.get('ry', 0)))
        if r == 0: return f"M{x},{y}h{w}v{h}h{-w}z"
        return (f"M{x+r},{y}h{w-2*r}a{r},{r} 0 0 1 {r},{r}v{h-2*r}a{r},{r} 0 0 1 {-r},{r}"
                f"h{-(w-2*r)}a{r},{r} 0 0 1 {-r},{-r}v{-(h-2*r)}a{r},{r} 0 0 1 {r},{-r}z")
    raise SystemExit(f"unsupported {tag}")
def camel(n): return ''.join(p.capitalize() for p in n.split('-'))
out = []
for spec in names:
    file, _, kt = spec.partition('=')
    root = ET.parse(os.path.join(src, file + '.svg')).getroot()
    paths = [conv(e) for e in root if e.tag.split('}')[-1] != 'title']
    body = ',\n        '.join('"' + p + '"' for p in paths)
    out.append(f'    val {kt or camel(file)} = icon(\n        "{file}",\n        {body},\n    )')
print('\n'.join(out))
