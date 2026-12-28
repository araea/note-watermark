#!/usr/bin/env python3
"""Compile the SVG artwork into Android vectors and check its layout (Python stdlib only)."""
from pathlib import Path
import argparse
import math
import re
import xml.etree.ElementTree as ET

ROOT = Path(__file__).resolve().parents[1]
SVG = '{http://www.w3.org/2000/svg}'
ANDROID = 'http://schemas.android.com/apk/res/android'
AAPT = 'http://schemas.android.com/aapt'
ET.register_namespace('android', ANDROID)
ET.register_namespace('aapt', AAPT)

# Layout contract on the 108dp adaptive canvas (centre 54, 54): one centred glyph.
SAFE_RADIUS = 33.0            # the glyph stays inside the 66dp safe circle
SAFE_MARGIN = 0.5             # ... with at least half a dp of breathing room
CENTER = (54.0, 54.0)
CENTER_TOLERANCE = 0.5        # glyph bounding box centred on the canvas
GLYPH_HEIGHT = (44.0, 51.0)   # normal logo scale: 61–71% of the 72dp visible frame
LEGACY_CLIP = 'M22 0H50Q72 0 72 22V50Q72 72 50 72H22Q0 72 0 50V22Q0 0 22 0Z'


def attrs(**values):
    return {f'{{{ANDROID}}}{key}': str(value) for key, value in values.items()}


def num(value):
    text = f'{float(value):.3f}'.rstrip('0').rstrip('.')
    return '0' if text in ('', '-0') else text


# --------------------------------------------------------------------------- vectors

def rounded_rect_path(x, y, width, height, rx, ry):
    if rx <= 0 or ry <= 0:
        return f'M {num(x)} {num(y)} H {num(x + width)} V {num(y + height)} H {num(x)} Z'
    rx, ry = min(rx, width / 2), min(ry, height / 2)
    parts = [f'M {num(x + rx)} {num(y)}']
    if width - 2 * rx > 0:
        parts.append(f'H {num(x + width - rx)}')
    parts.append(f'A {num(rx)} {num(ry)} 0 0 1 {num(x + width)} {num(y + ry)}')
    if height - 2 * ry > 0:
        parts.append(f'V {num(y + height - ry)}')
    parts.append(f'A {num(rx)} {num(ry)} 0 0 1 {num(x + width - rx)} {num(y + height)}')
    if width - 2 * rx > 0:
        parts.append(f'H {num(x + rx)}')
    parts.append(f'A {num(rx)} {num(ry)} 0 0 1 {num(x)} {num(y + height - ry)}')
    if height - 2 * ry > 0:
        parts.append(f'V {num(y + ry)}')
    parts.append(f'A {num(rx)} {num(ry)} 0 0 1 {num(x + rx)} {num(y)} Z')
    return ' '.join(parts)


def shape_of(element, offset=(0.0, 0.0)):
    """Return (pathData, fill, fillOpacity, evenOdd) for a path or rect."""
    dx, dy = offset
    if element.tag == SVG + 'rect':
        unsupported = set(element.attrib) - {'x', 'y', 'width', 'height', 'rx', 'ry',
                                             'fill', 'fill-opacity', 'fill-rule'}
        if unsupported:
            raise ValueError(f'Unsupported SVG attributes: {unsupported}')
        x = float(element.get('x', 0)) + dx
        y = float(element.get('y', 0)) + dy
        width = float(element.get('width'))
        height = float(element.get('height'))
        if element.get('rx') is None and element.get('ry') is None:
            rx = ry = 0.0
        elif element.get('rx') is None:
            rx = ry = float(element.get('ry'))
        elif element.get('ry') is None:
            rx = ry = float(element.get('rx'))
        else:
            rx, ry = float(element.get('rx')), float(element.get('ry'))
        d = rounded_rect_path(x, y, width, height, rx, ry)
    elif element.tag == SVG + 'path':
        unsupported = set(element.attrib) - {'d', 'fill', 'fill-opacity', 'fill-rule'}
        if unsupported:
            raise ValueError(f'Unsupported SVG attributes: {unsupported}')
        d = element.attrib['d']
    else:
        raise ValueError(f'Unsupported artwork element: {element.tag}')
    return (d, element.get('fill', '#000000'), element.get('fill-opacity', '1'),
            element.get('fill-rule') == 'evenodd')


def parse_transform(value):
    """Parse translate()/scale() into (tx, ty, sx, sy); reject anything else."""
    tx = ty = 0.0
    sx = sy = 1.0
    for name, raw in re.findall(r'([a-zA-Z]+)\(([^)]*)\)', value or ''):
        values = [float(v) for v in re.split(r'[,\s]+', raw.strip()) if v]
        if name == 'translate':
            tx += sx * values[0]
            ty += sy * (values[1] if len(values) > 1 else 0.0)
        elif name == 'scale':
            sx *= values[0]
            sy *= values[1] if len(values) > 1 else values[0]
        else:
            raise ValueError(f'Unsupported transform: {name}')
    return tx, ty, sx, sy


def gradient_element(gradient, offset):
    dx, dy = offset
    if gradient.tag == SVG + 'linearGradient':
        compiled = ET.Element('gradient', attrs(type='linear',
            startX=num(float(gradient.attrib['x1']) + dx), startY=num(float(gradient.attrib['y1']) + dy),
            endX=num(float(gradient.attrib['x2']) + dx), endY=num(float(gradient.attrib['y2']) + dy)))
    elif gradient.tag == SVG + 'radialGradient':
        compiled = ET.Element('gradient', attrs(type='radial',
            centerX=num(float(gradient.attrib['cx']) + dx), centerY=num(float(gradient.attrib['cy']) + dy),
            gradientRadius=gradient.attrib['r']))
    else:
        raise ValueError(f'Unsupported gradient: {gradient.tag}')
    for stop in gradient:
        color = stop.attrib['stop-color']
        opacity = float(stop.attrib.get('stop-opacity', '1'))
        if opacity < 1:
            rgb = color.lstrip('#')
            if len(rgb) != 6:
                raise ValueError(f'Stop colours must be #RRGGBB: {color}')
            color = f'#{int(round(opacity * 255)):02X}{rgb.upper()}'
        ET.SubElement(compiled, 'item', attrs(offset=stop.attrib['offset'], color=color))
    return compiled


def emit(element, parent, gradients, offset, nested=False):
    """Translate one SVG element into the Android vector tree.

    Offset bakes a canvas translation into coloured shapes and gradient coordinates so
    gradient shaders never depend on how the platform applies group transforms.
    """
    dx, dy = offset
    if element.tag == SVG + 'g':
        tx, ty, sx, sy = parse_transform(element.get('transform'))
        if nested and (tx, ty, sx, sy) != (0.0, 0.0, 1.0, 1.0):
            raise ValueError('Nested transforms are not supported')
        tx += dx
        ty += dy
        container = parent
        child_offset = offset
        if (tx, ty, sx, sy) != (0.0, 0.0, 1.0, 1.0):
            for child in element.iter():
                if child.get('fill', '').startswith('url(#'):
                    raise ValueError('Gradient inside a transformed group is not supported')
            container = ET.SubElement(parent, 'group', attrs(
                translateX=num(tx), translateY=num(ty), scaleX=num(sx), scaleY=num(sy)))
            child_offset = (0.0, 0.0)
        for child in element:
            emit(child, container, gradients, child_offset, nested=True)
        return
    if element.tag == SVG + 'rect':
        if element.get('transform'):
            raise ValueError('Transforms on rects are not supported')
        d, fill, fill_opacity, even_odd = shape_of(element, offset)
    elif element.tag == SVG + 'path':
        if element.get('transform'):
            raise ValueError('Transforms on paths are not supported')
        d, fill, fill_opacity, even_odd = shape_of(element)
        if fill.startswith('url(#'):
            if offset != (0.0, 0.0):
                raise ValueError('Gradients on offset paths are not supported')
        elif offset != (0.0, 0.0):
            parent = ET.SubElement(parent, 'group',
                attrs(translateX=num(dx), translateY=num(dy)))
    else:
        raise ValueError(f'Unsupported artwork element: {element.tag}')
    path = ET.SubElement(parent, 'path', attrs(pathData=d,
        fillAlpha=fill_opacity, fillType='evenOdd' if even_odd else 'nonZero'))
    if fill.startswith('url(#'):
        gradient = gradients[fill[5:-1]]
        resource = ET.SubElement(path, f'{{{AAPT}}}attr', {'name': 'android:fillColor'})
        resource.append(gradient_element(gradient, offset))
    else:
        path.set(f'{{{ANDROID}}}fillColor', fill)


def vector(elements, gradients, *, size=108, viewport=108, clip=None, offset=(0.0, 0.0)):
    result = ET.Element('vector', attrs(width=f'{size}dp', height=f'{size}dp',
        viewportWidth=viewport, viewportHeight=viewport))
    parent = result
    if clip:
        parent = ET.SubElement(result, 'group')
        ET.SubElement(parent, 'clip-path', attrs(pathData=clip))
    for element in elements:
        emit(element, parent, gradients, offset)
    return result


def generate():
    svg = ET.parse(ROOT / 'artwork/icon.svg').getroot()
    gradients = {g.attrib['id']: g for g in svg.iter()
                 if g.tag in (SVG + 'linearGradient', SVG + 'radialGradient')}
    layers = {g.attrib['id']: list(g) for g in svg.iter(SVG + 'g') if 'id' in g.attrib}
    mono = list(ET.parse(ROOT / 'artwork/icon-monochrome.svg').getroot())
    outputs = {
        'drawable/ic_launcher_background.xml': vector(layers['background'], gradients),
        'drawable/ic_launcher_foreground.xml': vector(layers['foreground'], gradients),
        'drawable/ic_launcher_monochrome.xml': vector(mono, {}),
        'drawable/ic_brand_mark.xml': vector(layers['background'] + layers['foreground'],
            gradients, size=54, viewport=72, clip=LEGACY_CLIP, offset=(-18, -18)),
        'mipmap-anydpi/ic_launcher.xml': vector(layers['background'] + layers['foreground'],
            gradients, size=48, viewport=72, clip=LEGACY_CLIP, offset=(-18, -18)),
    }
    for api in (26, 33):
        adaptive = ET.Element('adaptive-icon')
        for layer in ('background', 'foreground') + (('monochrome',) if api == 33 else ()):
            ET.SubElement(adaptive, layer, attrs(drawable=f'@drawable/ic_launcher_{layer}'))
        outputs[f'mipmap-anydpi-v{api}/ic_launcher.xml'] = adaptive
    return outputs


# --------------------------------------------------------------------------- layout checks

PATH_TOKENS = re.compile(r'[MmLlHhVvQqCcSsTtAaZz]|-?(?:\d+\.?\d*|\.\d+)(?:[eE][-+]?\d+)?')


def arc_points(x1, y1, rx, ry, phi, large, sweep, x2, y2, steps=8):
    if x1 == x2 and y1 == y2:
        return []
    rx, ry = abs(rx), abs(ry)
    if rx == 0 or ry == 0:
        return [(x2, y2)]
    phi = math.radians(phi)
    cosphi, sinphi = math.cos(phi), math.sin(phi)
    dx, dy = (x1 - x2) / 2, (y1 - y2) / 2
    x1p = cosphi * dx + sinphi * dy
    y1p = -sinphi * dx + cosphi * dy
    lam = x1p * x1p / (rx * rx) + y1p * y1p / (ry * ry)
    if lam > 1:
        scale = math.sqrt(lam)
        rx *= scale
        ry *= scale
    numerator = rx * rx * ry * ry - rx * rx * y1p * y1p - ry * ry * x1p * x1p
    denominator = rx * rx * y1p * y1p + ry * ry * x1p * x1p
    coef = (-1 if large == sweep else 1) * math.sqrt(max(0.0, numerator / denominator))
    cxp = coef * rx * y1p / ry
    cyp = -coef * ry * x1p / rx
    cx = cosphi * cxp - sinphi * cyp + (x1 + x2) / 2
    cy = sinphi * cxp + cosphi * cyp + (y1 + y2) / 2

    def angle(ux, uy, vx, vy):
        dot = ux * vx + uy * vy
        norm = math.hypot(ux, uy) * math.hypot(vx, vy)
        a = math.acos(max(-1.0, min(1.0, dot / norm)))
        return -a if ux * vy - uy * vx < 0 else a

    ux, uy = (x1p - cxp) / rx, (y1p - cyp) / ry
    vx, vy = (-x1p - cxp) / rx, (-y1p - cyp) / ry
    theta = angle(1, 0, ux, uy)
    sweep_angle = angle(ux, uy, vx, vy)
    if not sweep and sweep_angle > 0:
        sweep_angle -= 2 * math.pi
    elif sweep and sweep_angle < 0:
        sweep_angle += 2 * math.pi
    points = []
    for i in range(1, steps + 1):
        a = theta + sweep_angle * i / steps
        points.append((cx + cosphi * rx * math.cos(a) - sinphi * ry * math.sin(a),
                       cy + sinphi * rx * math.cos(a) + cosphi * ry * math.sin(a)))
    return points


def sample_path(d, steps=8):
    """Sample a path outline (lines, quadratics, cubics and arcs) into points."""
    tokens = PATH_TOKENS.findall(d)
    points = []
    i = 0
    cx = cy = sx = sy = 0.0
    cmd = None

    def take(n):
        nonlocal i
        values = [float(tokens[i + k]) for k in range(n)]
        i += n
        return values

    while i < len(tokens):
        if tokens[i].isalpha():
            cmd = tokens[i]
            i += 1
            if cmd in 'Zz':
                points.append((sx, sy))
                cx, cy = sx, sy
                cmd = None
                continue
        if cmd is None:
            raise ValueError('Malformed path data')
        upper = cmd.upper()
        rel = cmd.islower()
        if upper == 'M':
            x, y = take(2)
            if rel:
                x += cx
                y += cy
            cx, cy = x, y
            sx, sy = x, y
            points.append((x, y))
            cmd = 'l' if rel else 'L'
        elif upper == 'L':
            x, y = take(2)
            if rel:
                x += cx
                y += cy
            points.append((x, y))
            cx, cy = x, y
        elif upper == 'H':
            x, = take(1)
            cx = x + cx if rel else x
            points.append((cx, cy))
        elif upper == 'V':
            y, = take(1)
            cy = y + cy if rel else y
            points.append((cx, cy))
        elif upper == 'Q':
            x1, y1, x, y = take(4)
            if rel:
                x1 += cx; y1 += cy; x += cx; y += cy
            x0, y0 = cx, cy
            for k in range(1, steps + 1):
                t = k / steps
                a, b, c = (1 - t) ** 2, 2 * (1 - t) * t, t * t
                points.append((a * x0 + b * x1 + c * x, a * y0 + b * y1 + c * y))
            cx, cy = x, y
        elif upper == 'C':
            x1, y1, x2, y2, x, y = take(6)
            if rel:
                x1 += cx; y1 += cy; x2 += cx; y2 += cy; x += cx; y += cy
            x0, y0 = cx, cy
            for k in range(1, steps + 1):
                t = k / steps
                a, b, c, e = (1 - t) ** 3, 3 * (1 - t) ** 2 * t, 3 * (1 - t) * t * t, t ** 3
                points.append((a * x0 + b * x1 + c * x2 + e * x, a * y0 + b * y1 + c * y2 + e * y))
            cx, cy = x, y
        elif upper == 'A':
            rx, ry, phi, large, sweep, x, y = take(7)
            if rel:
                x += cx; y += cy
            points.extend(arc_points(cx, cy, rx, ry, phi, bool(large), bool(sweep), x, y, steps))
            cx, cy = x, y
        else:
            raise ValueError(f'Unsupported path command for sampling: {cmd}')
    return points


def sample_element(element, matrix=(0.0, 0.0, 1.0, 1.0), steps=8):
    tx, ty, sx, sy = matrix
    dx, dy, bx, by = parse_transform(element.get('transform')) if element.tag == SVG + 'g' else (0, 0, 1, 1)
    combined = (tx + sx * dx, ty + sy * dy, sx * bx, sy * by)
    if element.tag == SVG + 'g':
        points = []
        for child in element:
            points.extend(sample_element(child, combined, steps))
        return points
    d = shape_of(element)[0]
    px, py, psx, psy = combined
    return [(px + psx * x, py + psy * y) for x, y in sample_path(d, steps)]


def bbox(points):
    xs = [p[0] for p in points]
    ys = [p[1] for p in points]
    return min(xs), min(ys), max(xs), max(ys)


def glyph_points(root, monochrome):
    """Collect the foreground glyph samples; the icon carries nothing else."""
    if monochrome:
        containers = [root]
    else:
        containers = [g for g in root.iter(SVG + 'g') if g.get('id') == 'foreground']
        if len(containers) != 1:
            raise SystemExit('artwork/icon.svg must contain one <g id="foreground">')
    points = []
    for container in containers:
        for child in container:
            if child.tag != SVG + 'g':
                raise SystemExit(f'Unexpected foreground element: {child.tag}')
            points.extend(sample_element(child))
    if not points:
        raise SystemExit('The foreground must contain the glyph')
    return points


def check_layout(name, points):
    worst = max(math.hypot(x - CENTER[0], y - CENTER[1]) for x, y in points)
    if worst > SAFE_RADIUS - SAFE_MARGIN:
        raise SystemExit(f'{name}: glyph reaches {worst:.2f} from centre '
                         f'(limit {SAFE_RADIUS - SAFE_MARGIN:.2f})')
    x0, y0, x1, y1 = bbox(points)
    cx, cy = (x0 + x1) / 2, (y0 + y1) / 2
    if abs(cx - CENTER[0]) > CENTER_TOLERANCE or abs(cy - CENTER[1]) > CENTER_TOLERANCE:
        raise SystemExit(f'{name}: glyph centre ({cx:.2f}, {cy:.2f}) is off canvas centre {CENTER}')
    width, height = x1 - x0, y1 - y0
    if not GLYPH_HEIGHT[0] <= height <= GLYPH_HEIGHT[1]:
        raise SystemExit(f'{name}: glyph height {height:.2f} is outside {GLYPH_HEIGHT}')
    return (f'{name}: glyph {width:.2f} × {height:.2f} at ({cx:.2f}, {cy:.2f}) '
            f'({height / 72 * 100:.1f}% of the 72dp frame) | safe radius {worst:.2f} '
            f'(limit {SAFE_RADIUS - SAFE_MARGIN:.2f})')


def validate():
    color_root = ET.parse(ROOT / 'artwork/icon.svg').getroot()
    mono_root = ET.parse(ROOT / 'artwork/icon-monochrome.svg').getroot()
    return [check_layout('icon.svg', glyph_points(color_root, False)),
            check_layout('icon-monochrome.svg', glyph_points(mono_root, True))]


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--check', action='store_true', help='fail if committed vectors differ from SVG')
    args = parser.parse_args()
    report = validate()
    for line in report:
        print(line)
    for name, element in generate().items():
        ET.indent(element, space='    ')
        text = ('<?xml version="1.0" encoding="utf-8"?>\n'
                '<!-- Generated by scripts/generate-icons.py; edit artwork/*.svg. -->\n'
                + ET.tostring(element, encoding='unicode') + '\n')
        path = ROOT / 'res' / name
        if args.check:
            if not path.exists() or path.read_text() != text:
                raise SystemExit(f'Out of date: {path}')
        else:
            path.parent.mkdir(parents=True, exist_ok=True)
            path.write_text(text)
    print('SVG / Android vectors are in sync' if args.check else 'Generated Android icon resources')


if __name__ == '__main__':
    main()
