//! Spatch's own names for the obfuscated Spotify classes and members it uses. Java, stubs and smali
//! edits write `S_<Class>` for a class and `S_<Owner>.<member>` for a field or method; before anything
//! is compiled or edited, `rewrite` swaps in the name in the supported build, from
//! `tools/port/aliases.tsv` (a column per build). A class cell is `<smali folder>/<class>`; a member
//! cell is the bare obfuscated name, and its owner may be a class alias or a real class name.

use crate::Result;
use crate::input::VERSION_NAME;
use std::collections::HashMap;
use std::sync::OnceLock;

const ALIASES: &str = include_str!("../../../tools/port/aliases.tsv");

/// alias -> (smali folder, name) in the supported build; members have no folder.
type Parsed<'a> = std::result::Result<HashMap<&'a str, (&'a str, &'a str)>, String>;

fn table() -> &'static Parsed<'static> {
    static TABLE: OnceLock<Parsed<'static>> = OnceLock::new();
    TABLE.get_or_init(|| parse(ALIASES, VERSION_NAME))
}

/// A blank cell means the alias isn't used for that build; it only fails if something asks for it.
fn parse<'a>(text: &'a str, build: &str) -> Parsed<'a> {
    let mut rows = text.lines().filter(|l| !l.is_empty() && !l.starts_with('#'));
    let header: Vec<&str> = rows.next().ok_or("tools/port/aliases.tsv is empty")?.split('\t').collect();
    let column = header
        .iter()
        .position(|h| *h == build)
        .ok_or_else(|| format!("tools/port/aliases.tsv has no column for Spotify {build}"))?;
    let mut table = HashMap::new();
    for row in rows {
        let cells: Vec<&str> = row.split('\t').collect();
        let cell = cells.get(column).copied().unwrap_or("");
        if cell.is_empty() {
            continue;
        }
        if cell.ends_with('?') {
            return Err(format!("S_{} is an unconfirmed match in Spotify {build} ({cell}); check it and drop the ?", cells[0]));
        }
        let entry = if cells[0].contains('.') {
            if !cell.chars().all(|c| c.is_ascii_alphanumeric() || c == '_' || c == '$') {
                return Err(format!("S_{}: bad member {cell:?} for Spotify {build}", cells[0]));
            }
            ("", cell)
        } else {
            cell.split_once('/').ok_or_else(|| format!("S_{}: bad cell {cell:?} for Spotify {build}", cells[0]))?
        };
        if table.insert(cells[0], entry).is_some() {
            return Err(format!("S_{} is listed twice", cells[0]));
        }
    }
    Ok(table)
}

fn lookup(alias: &str) -> Result<(&'static str, &'static str)> {
    let table = table().as_ref().map_err(|e| e.clone())?;
    table
        .get(alias)
        .copied()
        .ok_or_else(|| format!("unknown Spotify alias S_{alias} for Spotify {VERSION_NAME}").into())
}

/// The text with every whole `S_<Class>` and `S_<Owner>.<member>` replaced by its name in the supported build.
pub fn rewrite(text: &str) -> Result<String> {
    let bytes = text.as_bytes();
    let word = |b: u8| b.is_ascii_alphanumeric() || b == b'_';
    let (mut out, mut copied, mut i) = (String::with_capacity(text.len()), 0, 0);
    while let Some(found) = text[i..].find("S_") {
        let at = i + found;
        let start = at + 2;
        let ident = |from: usize| from + text[from..].find(|c: char| !c.is_ascii_alphanumeric()).unwrap_or(text.len() - from);
        let mut end = ident(start);
        // `S_Owner.member` names a member when a lowercase identifier follows the dot.
        if text[end..].starts_with('.') && text[end + 1..].starts_with(|c: char| c.is_ascii_lowercase()) {
            end = ident(end + 1);
        }
        let alias = &text[start..end];
        if (at == 0 || !word(bytes[at - 1])) && alias.starts_with(|c: char| c.is_ascii_uppercase()) {
            out.push_str(&text[copied..at]);
            out.push_str(lookup(alias)?.1);
            copied = end;
        }
        i = end.max(start);
    }
    out.push_str(&text[copied..]);
    Ok(out)
}

/// Spatch's Retrofit annotations (android/ui/bridge/Http.java) and the alias of Spotify's class for each.
const RETROFIT: [(&str, &str); 7] = [
    ("GET", "Get"),
    ("POST", "Post"),
    ("Headers", "Headers"),
    ("Path", "Path"),
    ("Body", "Body"),
    ("QueryMap", "QueryMap"),
    ("HeaderMap", "HeaderMap"),
];

/// In a source that imports `spatch.Http`, turns `@GET` and friends into `@p.S_<alias>` for `rewrite` to
/// resolve; Spotify's Retrofit ignores any annotation class but its own. Other sources pass unchanged.
pub fn retrofit(src: &str) -> String {
    if !src.contains("import spatch.Http.") {
        return src.to_owned();
    }
    let mut out = String::with_capacity(src.len());
    let mut rest = src;
    while let Some(at) = rest.find('@') {
        out.push_str(&rest[..=at]);
        let after = &rest[at + 1..];
        let len = after.find(|c: char| !(c.is_ascii_alphanumeric() || c == '_')).unwrap_or(after.len());
        match RETROFIT.iter().find(|(own, _)| *own == &after[..len]) {
            Some((_, alias)) => {
                out.push_str("p.S_");
                out.push_str(alias);
            }
            None => out.push_str(&after[..len]),
        }
        rest = &after[len..];
    }
    out.push_str(rest);
    out
}

/// A smali file named by an alias (`S_AccountSwitcher`) or by its path, as it sits in the decoded tree.
pub fn smali_file(file: &str) -> Result<String> {
    match file.strip_prefix("S_") {
        Some(alias) => {
            let (folder, class) = lookup(alias)?;
            if folder.is_empty() {
                return Err(format!("S_{alias} is a member, not a smali file").into());
            }
            Ok(format!("{folder}/p/{class}.smali"))
        }
        None => Ok(file.to_string()),
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    const TABLE: &str = "# note\nalias\t1.0\t2.0\nCard\tsmali_classes2/ab1\tsmali/cd2\nCard.title\tb\te\nTile\tsmali/x9\tsmali/y8?\nOld\tsmali/q1\n";

    #[test]
    fn every_alias_for_the_supported_build_has_a_class() {
        let table = table().as_ref().unwrap();
        assert!(!table.is_empty());
        assert!(table.iter().all(|(alias, (f, c))| !c.is_empty() && (alias.contains('.') == f.is_empty())));
        assert!(table.values().all(|(f, _)| f.is_empty() || f.starts_with("smali")));
    }

    #[test]
    fn a_column_is_chosen_by_build() {
        let t = parse(TABLE, "1.0").unwrap();
        assert_eq!(t["Card"], ("smali_classes2", "ab1"));
        assert_eq!(t["Card.title"], ("", "b"));
        assert!(parse("alias\t1.0\nCard.title\tsmali/x\n", "1.0").unwrap_err().contains("bad member"));
        assert!(parse(TABLE, "2.0").unwrap_err().contains("S_Tile is an unconfirmed match"));
        assert!(parse(TABLE, "3.0").unwrap_err().contains("no column"));
    }

    #[test]
    fn rewrite_swaps_whole_aliases_only() {
        let (folder, switcher) = table().as_ref().unwrap()["AccountSwitcher"];
        assert_eq!(
            rewrite("Lp/S_AccountSwitcher;->l:Z p.S_AccountSwitcher x").unwrap(),
            format!("Lp/{switcher};->l:Z p.{switcher} x")
        );
        let saved = table().as_ref().unwrap()["AccountSwitcher.savedAccounts"].1;
        assert_eq!(
            rewrite("getMethod(\"S_AccountSwitcher.savedAccounts\") Lp/S_AccountSwitcher;->S_AccountSwitcher.dispatcher:").unwrap(),
            format!("getMethod(\"{saved}\") Lp/{switcher};->l:")
        );
        assert_eq!(rewrite("S_AccountSwitcher.Upper").unwrap(), format!("{switcher}.Upper"));
        assert!(smali_file("S_AccountSwitcher.savedAccounts").is_err());
        assert_eq!(rewrite("MY_S_Thing S_lower S_").unwrap(), "MY_S_Thing S_lower S_");
        assert!(rewrite("S_NoSuchClass").unwrap_err().to_string().contains("S_NoSuchClass"));
        assert_eq!(smali_file("S_AccountSwitcher").unwrap(), format!("{folder}/p/{switcher}.smali"));
        assert_eq!(smali_file("smali/p/abc.smali").unwrap(), "smali/p/abc.smali");
    }

    #[test]
    fn retrofit_annotations_become_spotify_classes() {
        let src = "import spatch.Http.*;\n@GET(\"a\") @Headers(\"b\") x(@HeaderMap Map m, @Path(\"p\") String s); @Override @GETTER";
        let out = rewrite(&retrofit(src)).unwrap();
        let class = |alias: &str| table().as_ref().unwrap()[alias].1;
        assert!(out.contains(&format!("@p.{}(\"a\")", class("Get"))));
        assert!(out.contains(&format!("@p.{} Map", class("HeaderMap"))), "HeaderMap must not be read as Headers");
        assert!(out.contains("@Override @GETTER"));
        assert_eq!(retrofit("@GET(\"a\")"), "@GET(\"a\")", "only sources importing Http are touched");
    }
}
