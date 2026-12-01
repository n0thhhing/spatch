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

    params, result = descriptor[1:].split(")")
    types = TYPE.findall(params)
    if "".join(types) != params:
        raise ValueError(f"Invalid method descriptor {descriptor}")
    args = ", ".join(f"{java_type(param)} arg{i}" for i, param in enumerate(types))
    if name == "<init>":
        # Orbit instantiates these native-handle wrappers via JNI NewObject, so the constructor must be a
        # real (empty) body, not a throwing stub. The native side fills nThis.
        return f"    public {class_name}({args}) {{}}"
    elif kind == "method" and name == "getNThis" and descriptor == "()J" and class_kind == "class":
        # The *API interfaces expose the native handle through getNThis(); the core calls it to recover the
        # scope/session pointer. On the concrete native-handle class, return the nThis field it carries.
        return "    public long getNThis() {\n        return nThis;\n    }"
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
            kind, owner = line.split("\t")
            if owner in classes or kind not in ("class", "interface"):
                raise ValueError(f"Invalid class declaration {line}")
            classes[owner] = (kind, [])
        else:
            classes[owner][1].append(line[1:].split("\t"))

    for owner, (kind, members) in classes.items():
        package, name = owner.rsplit("/", 1)
        modifiers = "final " if kind == "class" else ""
        interfaces = [row[1].replace("/", ".") for row in members if row[0] == "implements"]
        body = [row for row in members if row[0] != "implements"]
        implements = f" implements {', '.join(interfaces)}" if interfaces else ""
        contents = "\n\n".join(member(*row, kind, name) for row in body)
        path = output / (owner + ".java")
        path.parent.mkdir(parents=True, exist_ok=True)
        path.write_text(f"package {package.replace('/', '.')};\n\n"
                        f"public {modifiers}{kind} {name}{implements} {{\n{contents}\n}}\n")


if __name__ == "__main__":
    main()
