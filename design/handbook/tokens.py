"""Resolve the project's DTCG token subset without guessing missing values."""
from __future__ import annotations

import json
import re
from pathlib import Path


class Tokens:
    def __init__(self, path: Path):
        self.document = json.loads(path.read_text())
        self.items: dict[str, dict] = {}
        self._walk(self.document)
        for name in self.items:
            self.value(name)

    def _walk(self, node, prefix=""):
        if "$value" in node:
            if "$type" not in node or not node.get("$description"):
                raise ValueError(f"Token requires type and description: {prefix}")
            self.items[prefix] = node
            return
        for key, value in node.items():
            if not key.startswith("$") and isinstance(value, dict):
                self._walk(value, f"{prefix}.{key}".strip("."))

    def value(self, name, stack=()):
        if name not in self.items:
            raise ValueError(f"Unknown token: {name}")
        if name in stack:
            raise ValueError(f"Cyclic token: {' -> '.join((*stack, name))}")

        def resolve(value):
            if isinstance(value, str) and re.fullmatch(r"\{[^{}]+\}", value):
                return self.value(value[1:-1], (*stack, name))
            if isinstance(value, dict):
                return {k: resolve(v) for k, v in value.items()}
            if isinstance(value, list):
                return [resolve(v) for v in value]
            return value

        return resolve(self.items[name]["$value"])

    def css_value(self, name):
        value = self.value(name)
        kind = self.items[name]["$type"]
        if kind == "color":
            if value.get("colorSpace") != "srgb" or len(value.get("components", [])) != 3:
                raise ValueError(f"Unsupported color representation: {name}")
            rgb = [round(x * 255) for x in value["components"]]
            alpha = value.get("alpha", 1)
            return f"rgba({rgb[0]}, {rgb[1]}, {rgb[2]}, {alpha})"
        if kind in ("dimension", "duration"):
            return f'{value["value"]}{value["unit"]}'
        if kind in ("number", "fontWeight"):
            return str(value)
        if kind == "fontFamily":
            return ", ".join(f'"{x}"' if " " in x else x for x in value)
        if kind == "cubicBezier":
            return "cubic-bezier(" + ",".join(map(str, value)) + ")"
        if kind == "shadow":
            c = value["color"]
            rgb = [round(x * 255) for x in c["components"]]
            dimensions = " ".join(f'{value[k]["value"]}{value[k]["unit"]}' for k in ("offsetX", "offsetY", "blur", "spread"))
            return f'{dimensions} rgba({rgb[0]},{rgb[1]},{rgb[2]},{c.get("alpha",1)})'
        raise ValueError(f"Unsupported token type: {kind}")

    def display(self, name):
        value = self.value(name)
        if self.items[name]["$type"] == "color":
            return "#" + "".join(f"{round(x*255):02X}" for x in value["components"])
        return self.css_value(name)

    def css(self):
        base = []
        for name in self.items:
            if name.startswith(("color.dark.", "color.light.", "shadow.dark.", "shadow.light.")):
                continue
            base.append(f"--{name.replace('.', '-')}: {self.css_value(name)};")
        chunks = [":root {\n" + "\n".join(base) + "\n}"]
        for mode in ("dark", "light"):
            declarations = [f"--{name.rsplit('.',1)[-1]}: {self.css_value(name)};" for name in self.items if name.startswith(f"color.{mode}.")]
            declarations += [f"--shadow-{name.rsplit('.',1)[-1]}: {self.css_value(name)};" for name in self.items if name.startswith(f"shadow.{mode}.")]
            selector = '[data-appearance="dark"]' if mode == "dark" else '[data-appearance="light"]'
            chunks.append(selector + " {\n" + "\n".join(declarations) + "\n}")
        for accent, appearances in self.document['color']['accent'].items():
            for mode, roles in appearances.items():
                declarations = [f"--{role}: {self.css_value(f'color.accent.{accent}.{mode}.{role}')};" for role in roles]
                chunks.append(f'[data-appearance="{mode}"][data-accent="{accent}"] {{\n' + '\n'.join(declarations) + '\n}')
        for scheme, appearances in self.document['color']['scheme'].items():
            for mode, roles in appearances.items():
                declarations = [f"--{role}: {self.css_value(f'color.scheme.{scheme}.{mode}.{role}')};" for role in roles]
                chunks.append(f'[data-appearance="{mode}"][data-color-scheme="{scheme}"] {{\n' + '\n'.join(declarations) + '\n}')
        return "\n".join(chunks)

    def scheme_contrast_rows(self):
        rows=[]
        for scheme, appearances in self.document['color']['scheme'].items():
            for mode, roles in appearances.items():
                def name(role):
                    return f'color.scheme.{scheme}.{mode}.{role}' if role in roles else f'color.{mode}.{role}'
                for fg,bg,minimum in [('onAction','action',4.5),('onSwitch','switchOn',4.5),('switchOn','surface',3),('onAccentSoft','accentSoft',4.5),('accentInk','surface',4.5),('glassSelected','glassSolidSelected',4.5),('focus','surface',3),('focus','raised',3),('focusOnPaper','paper',3),('accentBorder','accentSoft',3)]:
                    rows.append((scheme,mode,fg,bg,self.contrast(name(fg),name(bg)),minimum))
        return rows

    def accent_contrast_rows(self):
        rows=[]
        for accent in self.document['color']['accent']:
            for mode in ('dark','light'):
                prefix=f'color.accent.{accent}.{mode}.'
                pairs=[('onAction','action',4.5),('onAccentSoft','accentSoft',4.5)]
                for fg,bg,minimum in pairs:
                    rows.append((accent,mode,fg,bg,self.contrast(prefix+fg,prefix+bg),minimum))
                for fg,backgrounds,minimum in [('accentInk',['canvas','surface','raised'],4.5),('glassSelected',['glassSolidSelected'],4.5),('focus',['canvas','surface','raised'],3),('focusOnPaper',['paper'],3),('accentBorder',['canvas','surface'],3)]:
                    for bg in backgrounds:
                        rows.append((accent,mode,fg,bg,self.contrast(prefix+fg,f'color.{mode}.{bg}'),minimum))
        return rows

    def contrast(self, foreground, background):
        def luminance(name):
            components = self.value(name)["components"]
            linear = [x / 12.92 if x <= .04045 else ((x + .055) / 1.055) ** 2.4 for x in components]
            return sum(a*b for a,b in zip(linear,(.2126,.7152,.0722)))
        a,b=sorted([luminance(foreground),luminance(background)])
        return (b+.05)/(a+.05)

    def contrast_rows(self):
        rows=[]
        for mode in ("dark","light"):
            for fg,bg in [("ink","canvas"),("ink","surface"),("secondary","surface"),("muted","surface"),("onAction","action"),("onPaper","paper"),("danger","surface"),("warning","surface"),("success","surface"),("info","surface"),("glassInk","glassSolid"),("glassSelected","glassSolidSelected")]:
                ratio=self.contrast(f"color.{mode}.{fg}",f"color.{mode}.{bg}")
                rows.append((mode,fg,bg,ratio))
        return rows
