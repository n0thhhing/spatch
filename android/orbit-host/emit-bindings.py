import re
import sys
from pathlib import Path


PRIMITIVES = dict(zip("VZBCSIJFD", (
    "void", "boolean", "byte", "char", "short", "int", "long", "float", "double",
)))
TYPE = re.compile(r"\[*(?:L[\w/$]+;|[VZBCSIJFD])")


def java_type(descriptor):
    element = descriptor.lstrip("[")
    name = element[1:-1].replace("/", ".") if element.startswith("L") else PRIMITIVES[element]
    return name + "[]" * (len(descriptor) - len(element))


def member(kind, name, descriptor, class_kind, class_name):
    if kind == "field":
        return f"    private {java_type(descriptor)} {name};"
    if kind == "constructor" and name == "<init>" and descriptor == "()V":
        return f"    private {class_name}() {{}}"

    params, result = descriptor[1:].split(")")
    types = TYPE.findall(params)
    if "".join(types) != params:
        raise ValueError(f"Invalid method descriptor {descriptor}")
    args = ", ".join(f"{java_type(param)} arg{i}" for i, param in enumerate(types))
    if name == "<init>":
        signature = f"public {class_name}({args})"
    else:
        modifiers = {
            "method": "", "static-method": "static ", "native": "native ",
            "static-native": "static native ",
        }[kind]
        signature = f"public {modifiers}{java_type(result)} {name}({args})"
        if class_kind == "interface" or kind.endswith("native"):
            return "    " + signature + ";"

    message = f"{class_name}.{name} is unavailable in the Orbit load test"
    return f'    {signature} {{\n        throw new UnsupportedOperationException("{message}");\n    }}'


def main():
    abi, output = map(Path, sys.argv[1:])
    classes = {}
    for line in abi.read_text().splitlines():
        if not line.strip():
            continue
        if not line.startswith("\t"):
            kind, owner, *interfaces = line.split("\t")
            if owner in classes or kind not in ("class", "interface") or (interfaces and kind != "class"):
                raise ValueError(f"Invalid class declaration {line}")
            classes[owner] = (kind, interfaces, [])
        else:
            classes[owner][2].append(line[1:].split("\t"))

    for owner, (kind, interfaces, members) in classes.items():
        package, name = owner.rsplit("/", 1)
        modifiers = "final " if kind == "class" else ""
        declaration = f"public {modifiers}{kind} {name}"
        if interfaces:
            declaration += " implements " + ", ".join(interface.replace("/", ".") for interface in interfaces)
        contents = "\n\n".join(member(*row, kind, name) for row in members)
        path = output / (owner + ".java")
        path.parent.mkdir(parents=True, exist_ok=True)
        path.write_text(f"package {package.replace('/', '.')};\n\n"
                        f"{declaration} {{\n{contents}\n}}\n")


if __name__ == "__main__":
    main()
