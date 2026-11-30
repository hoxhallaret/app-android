#!/usr/bin/env python3
"""Make the app's style.css work on OLD Android WebViews (Android 6-9 phones that never updated WebView).

Runs only on the copy that goes INTO the Android app (CI step "Copy website into the app"); the source
style.css stays clean. Every fix is a FALLBACK placed before / beside the modern rule, so new WebViews
keep exactly the same look and old ones get a close copy instead of a broken layout:

  inset:X                     -> top/right/bottom/left before it                    (WebView < 87)
  clamp()/min()/max()         -> a px value computed for a 400x800 phone before it  (WebView < 79)
  color-mix(in srgb,C P%,transparent) -> rgba(...) before it, --x-rgb helpers       (WebView < 111)
  overflow:clip / dvh         -> overflow:hidden / vh before it
  flex "gap"                  -> html.nofgap rules with margins (index.html detects support)   (< 84)
  aspect-ratio on boxes       -> padding-top trick inside @supports not (aspect-ratio:1)       (< 88)

Usage: python3 oldwebview.py path/to/style.css   (rewrites the file in place, prints a short report)
"""
import re, sys

VW, VH, REM = 4.0, 8.0, 16.0          # 1vw / 1vh / 1rem in px on a typical 400x800 phone
REPORT = {}


def note(k):
    REPORT[k] = REPORT.get(k, 0) + 1


# ---------------------------------------------------------------- tiny CSS parser
def split_top(s, sep):
    """split s by sep, ignoring separators inside () or quotes"""
    out, depth, q, cur = [], 0, None, []
    for ch in s:
        if q:
            cur.append(ch)
            if ch == q:
                q = None
            continue
        if ch in '"\'':
            q = ch
        elif ch == '(':
            depth += 1
        elif ch == ')':
            depth -= 1
        if ch == sep and depth == 0:
            out.append(''.join(cur)); cur = []
        else:
            cur.append(ch)
    out.append(''.join(cur))
    return out


def parse(css, i=0):
    """returns (list of nodes, index). node = ('rule', prelude, body) | ('at', prelude, children|None) | ('raw', text)"""
    nodes, buf, q = [], [], None
    while i < len(css):
        ch = css[i]
        if q:
            buf.append(ch)
            if ch == q:
                q = None
            i += 1
            continue
        if css.startswith('/*', i):
            j = css.find('*/', i + 2)
            j = len(css) if j < 0 else j + 2
            i = j
            continue
        if ch in '"\'':
            q = ch; buf.append(ch); i += 1; continue
        if ch == '{':
            pre = ''.join(buf).strip(); buf = []
            if pre.startswith('@') and not re.match(r'@(font-face|page)\b', pre):
                if re.match(r'@(-webkit-)?keyframes\b', pre):
                    # keep keyframes as nested rules too (their decls may hold color-mix)
                    kids, i = parse(css, i + 1)
                    nodes.append(('at', pre, kids))
                else:
                    kids, i = parse(css, i + 1)
                    nodes.append(('at', pre, kids))
                continue
            # style rule: read body up to matching }
            depth, j, qq = 1, i + 1, None
            while j < len(css) and depth:
                c = css[j]
                if qq:
                    if c == qq:
                        qq = None
                elif c in '"\'':
                    qq = c
                elif c == '{':
                    depth += 1
                elif c == '}':
                    depth -= 1
                j += 1
            nodes.append(('rule', pre, css[i + 1:j - 1]))
            i = j
            continue
        if ch == '}':
            if ''.join(buf).strip():
                nodes.append(('raw', ''.join(buf).strip()))
            return nodes, i + 1
        if ch == ';' and ''.join(buf).strip().startswith('@'):
            nodes.append(('raw', ''.join(buf).strip() + ';')); buf = []; i += 1; continue
        buf.append(ch); i += 1
    if ''.join(buf).strip():
        nodes.append(('raw', ''.join(buf).strip()))
    return nodes, i


def decls(body):
    out = []
    for d in split_top(body, ';'):
        d = d.strip()
        if not d:
            continue
        if ':' not in d:
            out.append((None, d)); continue
        k, v = d.split(':', 1)
        out.append((k.strip(), v.strip()))
    return out


def emit(nodes):
    s = []
    for n in nodes:
        if n[0] == 'rule':
            s.append(n[1] + '{' + n[2] + '}')
        elif n[0] == 'at':
            s.append(n[1] + '{' + emit(n[2]) + '}')
        else:
            s.append(n[1])
    return '\n'.join(s)


# ---------------------------------------------------------------- value helpers
def hex_rgb(h):
    h = h.lstrip('#')
    if len(h) in (3, 4):
        h = ''.join(c * 2 for c in h[:3])
    return '%d,%d,%d' % (int(h[0:2], 16), int(h[2:4], 16), int(h[4:6], 16))


def px(term):
    """'12px' '4vw' '1.2rem' '3' -> float px or None"""
    term = term.strip()
    m = re.fullmatch(r'(-?[\d.]+)(px|vw|vh|rem|em|vmin|vmax|dvh|svh|lvh)?', term)
    if not m:
        inner = re.fullmatch(r'calc\((.*)\)', term)
        return calc(inner.group(1)) if inner else (evalfn(term) if re.match(r'(clamp|min|max)\(', term) else None)
    n, u = float(m.group(1)), m.group(2) or 'px'
    return n * {'px': 1, 'vw': VW, 'vh': VH, 'dvh': VH, 'svh': VH, 'lvh': VH, 'rem': REM, 'em': REM,
                'vmin': VW, 'vmax': VH}[u]


def calc(expr):
    toks = re.findall(r'-?[\d.]+[a-z%]*|[-+*/()]|clamp\([^()]*\)|min\([^()]*\)|max\([^()]*\)', expr)
    out = []
    for t in toks:
        if t in '+-*/()':
            out.append(t)
        else:
            if '%' in t:
                return None
            v = px(t) if re.search(r'[a-z]', t) else float(t)
            if v is None:
                return None
            out.append(repr(v))
    try:
        return float(eval(' '.join(out), {'__builtins__': {}}))
    except Exception:
        return None


def evalfn(term):
    m = re.fullmatch(r'(clamp|min|max)\((.*)\)', term.strip())
    if not m or 'var(' in term or '%' in term:
        return None
    args = [px(a) for a in split_top(m.group(2), ',')]
    if any(a is None for a in args):
        return None
    f = m.group(1)
    if f == 'clamp':
        return max(args[0], min(args[1], args[2])) if len(args) == 3 else None
    return min(args) if f == 'min' else max(args)


FN = re.compile(r'(clamp|min|max)\(')


def replace_fns(v):
    """replace every evaluable clamp/min/max(...) in a value with px; None if one can't be evaluated"""
    out, i = [], 0
    while True:
        m = FN.search(v, i)
        if not m:
            out.append(v[i:]); break
        if m.start() > 0 and (v[m.start() - 1].isalnum() or v[m.start() - 1] == '-'):
            out.append(v[i:m.end()]); i = m.end(); continue
        depth, j = 0, m.end() - 1
        while j < len(v):
            if v[j] == '(':
                depth += 1
            elif v[j] == ')':
                depth -= 1
                if depth == 0:
                    break
            j += 1
        val = evalfn(v[m.start():j + 1])
        if val is None:
            return None
        out.append(v[i:m.start()]); out.append('%gpx' % round(val, 1)); i = j + 1
    return ''.join(out)


CM = re.compile(r'color-mix\(in srgb,\s*(var\(--[\w-]+\)|#[0-9a-fA-F]{3,8})\s+([\d.]+)%\s*,\s*transparent\s*\)')


def cm_fallback(v):
    def rep(m):
        c, p = m.group(1), float(m.group(2)) / 100
        if c.startswith('#'):
            return 'rgba(%s,%g)' % (hex_rgb(c), p)
        return 'rgba(var(%s-rgb),%g)' % (c[4:-1], p)
    if 'color-mix(' not in v:
        return None
    nv = CM.sub(rep, v)
    return None if 'color-mix(' in nv else nv


# ---------------------------------------------------------------- the pass
FLEX, ASPECT = [], []


def fix_body(sel, body, ctx):
    ds, out = decls(body), []
    names = {k for k, _ in ds if k}
    for k, v in ds:
        if k is None:
            out.append(v); continue
        imp = ''
        # custom property with a plain hex colour -> also --x-rgb for rgba() fallbacks
        if k.startswith('--') and re.fullmatch(r'#[0-9a-fA-F]{3,8}', v):
            out.append('%s:%s' % (k, v)); out.append('%s-rgb:%s' % (k, hex_rgb(v))); note('--x-rgb'); continue
        if k == 'inset':
            p = split_top(v.replace('!important', '').strip(), ' ')
            p = [x for x in p if x]
            if 1 <= len(p) <= 4:
                t, r, b, l = (p * 4)[:4] if len(p) == 1 else (p + p)[:4] if len(p) == 2 else (p[0], p[1], p[2], p[1]) if len(p) == 3 else p
                imp = '!important' if '!important' in v else ''
                out += ['top:' + t + imp, 'right:' + r + imp, 'bottom:' + b + imp, 'left:' + l + imp]
                note('inset')
        if not k.startswith('--'):
            if FN.search(v):
                fb = replace_fns(v)
                if fb and fb != v:
                    out.append('%s:%s' % (k, fb)); note('clamp/min/max')
            if 'color-mix(' in v:
                fb = cm_fallback(v)
                if fb:
                    out.append('%s:%s' % (k, fb)); note('color-mix')
            if k == 'overflow' and v == 'clip':
                out.append('overflow:hidden'); note('overflow:clip')
            if re.search(r'\d(dvh|svh|lvh)\b', v):
                out.append('%s:%s' % (k, re.sub(r'(\d)(dvh|svh|lvh)\b', r'\1vh', v))); note('dvh')
        out.append('%s:%s' % (k, v))
    d = dict((k, v) for k, v in ds if k)
    # flex gap
    disp = d.get('display', '')
    gap = d.get('gap') or d.get('grid-gap')
    if 'flex' in disp and (gap or d.get('row-gap') or d.get('column-gap')):
        rg, cg = (split_top(gap, ' ') + [None])[:2] if gap else (d.get('row-gap'), d.get('column-gap'))
        rg = (rg or '').strip() or None
        cg = (cg or '').strip() or rg if gap else (d.get('column-gap') or None)
        if gap:
            cg = (split_top(gap, ' ')[1].strip() if len(split_top(gap, ' ')) > 1 else rg)
        fd = d.get('flex-direction', '') + ' ' + d.get('flex-flow', '')
        wrap = 'wrap' in (d.get('flex-wrap', '') + ' ' + d.get('flex-flow', '')) and 'nowrap' not in d.get('flex-wrap', '')
        FLEX.append((ctx, sel, rg, cg, 'column' in fd, wrap))
    if d.get('aspect-ratio') and d['aspect-ratio'] != 'auto':
        ASPECT.append((ctx, sel, d['aspect-ratio']))
    return ';'.join(out)


def walk(nodes, ctx):
    res = []
    for n in nodes:
        if n[0] == 'rule':
            res.append(('rule', n[1], fix_body(n[1], n[2], ctx)))
        elif n[0] == 'at':
            res.append(('at', n[1], walk(n[2], ctx + [n[1]] if n[1].startswith('@media') or n[1].startswith('@supports') else ctx)))
        else:
            res.append(n)
    return res


def ns(sel):
    return ','.join('html.nofgap ' + s.strip() for s in split_top(sel, ','))


def wrapctx(ctx, css):
    for c in reversed(ctx):
        css = c + '{' + css + '}'
    return css


def extra():
    out = []
    for ctx, sel, rg, cg, col, wrap in FLEX:
        if not (rg or cg) or any(':' in s and '::' in s for s in split_top(sel, ',')):
            continue
        kids = ','.join('html.nofgap ' + s.strip() + '>*' for s in split_top(sel, ','))
        sib = ','.join('html.nofgap ' + s.strip() + '>*+*' for s in split_top(sel, ','))
        if wrap:
            r = '%s{margin:calc(%s / 2) calc(%s / 2)}' % (kids, rg or '0px', cg or rg or '0px')
        elif col:
            r = '%s{margin-top:%s}' % (sib, rg or cg)
        else:
            r = '%s{margin-left:%s}' % (sib, cg or rg)
        out.append(wrapctx(ctx, r)); note('flex gap')
    for ctx, sel, ar in ASPECT:
        last = [s.strip() for s in split_top(sel, ',')]
        if any(c.startswith('@supports') for c in ctx) or any(s in HAND_MADE for s in last):
            continue
        if any(re.search(r'(^|[\s>+~])(img|canvas|video|iframe)$', s) or '::' in s or s in USED_PSEUDO for s in last):
            note('aspect-ratio skipped (own ::before/::after)')
            continue
        a = [float(x) for x in re.findall(r'[\d.]+', ar)] + [1]
        pct = 100.0 * a[1] / a[0] if a[0] else 100
        r = ('%s{content:"";float:left;width:1px;margin-left:-1px;padding-top:%.4f%%}%s{content:"";display:table;clear:both}'
             % (','.join(s + '::before' for s in last), pct, ','.join(s + '::after' for s in last)))
        out.append(wrapctx(ctx, '@supports not (aspect-ratio:1){' + r + '}')); note('aspect-ratio')
    return '\n'.join(out)


USED_PSEUDO = set()
HAND_MADE = set()   # selectors that already have a hand-written @supports not (aspect-ratio) fallback


def main(path):
    css = open(path, encoding='utf-8').read()
    USED_PSEUDO.update(m.strip() for m in re.findall(r'([^{},]+?)::?(?:before|after)', css))
    tree, _ = parse(css)
    for n in tree:
        if n[0] == 'at' and n[1].replace(' ', '').startswith('@supportsnot(aspect-ratio'):
            def grab(ns):
                for m in ns:
                    if m[0] == 'rule':
                        HAND_MADE.update(x.strip() for x in split_top(m[1], ','))
                    elif m[0] == 'at':
                        grab(m[2])
            grab(n[2])
    out = emit(walk(tree, [])) + '\n/* fallbacks for old WebViews (tools/oldwebview.py) */\n' + extra() + '\n'
    open(path, 'w', encoding='utf-8').write(out)
    print('oldwebview.py:', ', '.join('%s=%d' % kv for kv in sorted(REPORT.items())), '| bytes', len(css), '->', len(out))


if __name__ == '__main__':
    main(sys.argv[1])
