#!/usr/bin/env python3
"""Lumora's text, for translating it.

    python3 tools/i18n/strings.py export            the English text, one line each: key <TAB> text
    python3 tools/i18n/strings.py missing tr        only what Turkish doesn't have yet
    python3 tools/i18n/strings.py build tr my.tsv   writes app/src/main/res/values-tr/strings.xml from such a list
    ... --tv                                        the same for the TV app: what src/tv says beyond the phone's text,
                                                    written to app/src/tv/res; "# " lines are notes for the translator

Keys: a plain name, name#one / name#other (a plural's forms: every form YOUR language uses, see PLURALS) and
name@0, name@1 ... (a list's lines, in order). In the text: \\n is a line break, %1$s and %d stay as they are,
and nothing needs escaping. What a language lacks shows in English, so a part of it is fine too.
`build` keeps what the language already has and replaces only what your list names.
"""
import glob, html, os, re, sys
import xml.etree.ElementTree as E

ROOT = os.path.normpath(os.path.join(os.path.dirname(os.path.abspath(__file__)), "..", ".."))
TV = "--tv" in sys.argv
MAIN = os.path.join(ROOT, "app/src/main/res")
RES = os.path.join(ROOT, "app/src/tv/res") if TV else MAIN
MARK = re.compile(r"%(?:\d+\$)?[,\d.]*[sdf]|%%")
REF = re.compile(r"@string/\w+$")      # a list's line that is another string: it is translated there

# The plural forms each language uses (CLDR), by the folder's name after values-.
PLURALS = {
    "ar": "zero one two few many other", "pl": "one few many other", "ru": "one few many other", "ro": "one few other",
    "es": "one many other", "fr": "one many other", "it": "one many other", "pt-rBR": "one many other",
    "in": "other", "ko": "other", "ms": "other", "zh-rCN": "other",
}
def forms(lang): return PLURALS.get(lang, "one other").split()

def unescape(s):
    """An Android string as people read it."""
    s = s.strip(" \t\r\n")
    if len(s) > 1 and s[0] == s[-1] == '"': s = s[1:-1]
    else: s = re.sub(r"[ \t\r\n]+", " ", s)        # not \s: French's no-break spaces stay
    s = re.sub(r"\\u([0-9a-fA-F]{4})", lambda m: chr(int(m[1], 16)), s)
    return re.sub(r"\\(['\"@?\\])", r"\1", s)

def escape(s):
    s = s.replace("\\n", "\0").replace("\\", "\\\\").replace("\0", "\\n")
    s = s.replace("'", "\\'").replace('"', '\\"')
    if s[:1] in "@?": s = "\\" + s
    s = html.escape(s, quote=False)
    # A leading, trailing or double space only survives inside quotes.
    return f'"{s}"' if s != s.strip() or "  " in s else s

def read(folder, res=None):
    """{name: ('string', text) | ('plurals', {form: text}) | ('string-array', [text])}, in file order."""
    out = {}
    for f in sorted(glob.glob(os.path.join(res or RES, folder, "*.xml"))):
        for e in E.parse(f).getroot():
            if e.get("translatable") == "false" or e.tag not in ("string", "plurals", "string-array"): continue
            if e.tag == "string": v = unescape("".join(e.itertext()))
            elif e.tag == "plurals": v = {i.get("quantity"): unescape("".join(i.itertext())) for i in e}
            else:
                v = [unescape("".join(i.itertext())) for i in e]
                if all(REF.match(x) for x in v): continue             # a list of other strings
            out[e.get("name")] = (e.tag, v)
    return out

def english():
    """The English text: the TV app also says what the phone app does, in its words."""
    return {**read("values", MAIN), **read("values")} if TV else read("values")

def notes():
    """{name: the comment above it}."""
    out = {}
    for f in glob.glob(os.path.join(RES, "values", "*.xml")):
        for note, name in re.findall(r'<!--((?:(?!-->).)*)-->\s*<(?:string|plurals|string-array) name="(\w+)"', open(f, encoding="utf-8").read(), re.S):
            out[name] = " ".join(note.split())
    return out

def used():
    """Every name the app uses (the phone's, or the TV's)."""
    code = ""
    for pat in ("java/**/*.kt", "res/**/*.xml", "AndroidManifest.xml"):
        for f in glob.glob(os.path.join(ROOT, "app/src/tv" if TV else "app/src/main", pat), recursive=True):
            if "/res/values-" not in f: code += open(f, encoding="utf-8").read()
    return set(re.findall(r"R\.(?:string|plurals|array)\.(\w+)", code)) | set(re.findall(r"@(?:string|array|plurals)/(\w+)", code))

def lines(lang=None):
    have = read("values-" + lang) if lang else {}
    # What the phone's own list has is translated there, unless the TV says it in its own words.
    if TV:
        own = read("values")
        have = {**have, **{k: v for k, v in read("values-" + (lang or "de"), MAIN).items() if k not in own}}
    want = used()
    for name, (tag, v) in english().items():
        if name in have or name not in want: continue
        if tag == "string": yield name, v
        elif tag == "plurals":
            for q in forms(lang) if lang else v: yield f"{name}#{q}", v.get(q, v["other"])
        else:
            for i, x in enumerate(v):
                if not REF.match(x): yield f"{name}@{i}", x

def build(lang, path):
    source, have, new, bad = english(), read("values-" + lang), {}, []
    for n, line in enumerate(open(path, encoding="utf-8"), 1):
        line = line.rstrip("\n")
        if not line.strip() or line.startswith("# "): continue
        if "\t" not in line: bad.append(f"line {n}: no tab: {line[:60]}"); continue
        key, text = line.split("\t", 1)
        name, form = (re.split(r"[#@]", key, maxsplit=1) + [None])[:2]
        if name not in source: bad.append(f"line {n}: no such text: {key}"); continue
        tag, src = source[name]
        ref = src if tag == "string" else src.get(form, src["other"]) if tag == "plurals" else src[int(form)]
        # one / two / zero may say the number in words ("one title"); everything else keeps its marks.
        a, b = sorted(MARK.findall(ref)), sorted(MARK.findall(text))
        if a != b and not (tag == "plurals" and form in ("zero", "one", "two") and set(b) <= set(a)):
            bad.append(f"line {n}: {key}: has {b}, the English has {a}")
        if ref.count("\\n") != text.count("\\n"): bad.append(f"line {n}: {key}: line breaks differ")
        if not text.strip(): bad.append(f"line {n}: {key}: empty")
        if form is None: new[name] = (tag, text)
        else: new.setdefault(name, (tag, {}))[1][form] = text
    for name, (tag, v) in list(new.items()):
        if tag == "string": continue
        want = forms(lang) if tag == "plurals" else [str(i) for i in range(len(source[name][1]))]
        if tag == "string-array": v.update({str(i): x for i, x in enumerate(source[name][1]) if REF.match(x)})
        if set(v) != set(want): bad.append(f"{name}: has {sorted(v)}, needs {want}"); continue
        new[name] = (tag, v if tag == "plurals" else [v[i] for i in want])
    if bad: sys.exit("\n".join(bad))
    have.update(new)
    out = ['<?xml version="1.0" encoding="utf-8"?>',
           "<!-- Written by tools/i18n/strings.py, which also checks it. A better word? Change it here and send it. -->", "<resources>"]
    for name in source:
        if name not in have: continue
        tag, v = have[name]
        if tag == "string": out.append(f'    <string name="{name}">{escape(v)}</string>')
        else:
            out.append(f'    <{tag} name="{name}">')
            if tag == "plurals": out += [f'        <item quantity="{q}">{escape(v[q])}</item>' for q in forms(lang)]
            else: out += [f"        <item>{x if REF.match(x) else escape(x)}</item>" for x in v]
            out.append(f"    </{tag}>")
    folder = os.path.join(RES, "values-" + lang)
    os.makedirs(folder, exist_ok=True)
    with open(os.path.join(folder, "strings.xml"), "w", encoding="utf-8") as f: f.write("\n".join(out + ["</resources>", ""]))
    left = sum(1 for _ in lines(lang))
    print(f"values-{lang}: {len(have)} texts written, {left} lines still in English")

if __name__ == "__main__":
    a = [x for x in sys.argv[1:] if x != "--tv"]
    if a[:1] == ["export"] or a[:1] == ["missing"] and len(a) == 2:
        said = notes() if TV else {}
        for k, v in lines(a[1] if len(a) > 1 else None):
            note = said.pop(re.split("[#@]", k)[0], None)
            if note: print("# " + note)
            print(f"{k}\t{v}")
    elif a[:1] == ["build"] and len(a) == 3: build(a[1], a[2])
    else: sys.exit(__doc__)
