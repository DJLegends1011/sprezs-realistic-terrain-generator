//! Minimal NBT (Minecraft's binary tag format): enough to write chunks and level.dat, and to
//! read them back in tests.

use std::io;

/// A tag's value, of one of NBT's twelve types. Its name is held by the compound it is in, or
/// given when it is written as a root tag.
#[derive(Clone, Debug, PartialEq)]
pub enum Tag {
    /// A signed byte; also how NBT holds true and false (1 and 0).
    Byte(i8),
    /// A signed 16-bit integer.
    Short(i16),
    /// A signed 32-bit integer.
    Int(i32),
    /// A signed 64-bit integer.
    Long(i64),
    /// A 32-bit floating-point number.
    Float(f32),
    /// A 64-bit floating-point number.
    Double(f64),
    /// An array of bytes.
    ByteArray(Vec<u8>),
    /// A string, written as UTF-8 after its length in bytes (16 bits).
    String(String),
    /// Homogeneous list; the element type comes from the first item (End when empty).
    List(Vec<Tag>),
    /// Named tags, kept and written in the order given.
    Compound(Vec<(String, Tag)>),
    /// An array of 32-bit integers.
    IntArray(Vec<i32>),
    /// An array of 64-bit integers (chunks pack their block states and biomes into these).
    LongArray(Vec<i64>),
}

impl From<i8> for Tag {
    fn from(v: i8) -> Self {
        Tag::Byte(v)
    }
}
impl From<i32> for Tag {
    fn from(v: i32) -> Self {
        Tag::Int(v)
    }
}
impl From<i64> for Tag {
    fn from(v: i64) -> Self {
        Tag::Long(v)
    }
}
impl From<f32> for Tag {
    fn from(v: f32) -> Self {
        Tag::Float(v)
    }
}
impl From<f64> for Tag {
    fn from(v: f64) -> Self {
        Tag::Double(v)
    }
}
impl From<&str> for Tag {
    fn from(v: &str) -> Self {
        Tag::String(v.to_string())
    }
}
impl From<String> for Tag {
    fn from(v: String) -> Self {
        Tag::String(v)
    }
}

/// Builds a compound from `(name, value)` pairs.
pub fn compound<const N: usize>(fields: [(&str, Tag); N]) -> Tag {
    Tag::Compound(fields.into_iter().map(|(k, v)| (k.to_string(), v)).collect())
}

impl Tag {
    fn id(&self) -> u8 {
        match self {
            Tag::Byte(_) => 1,
            Tag::Short(_) => 2,
            Tag::Int(_) => 3,
            Tag::Long(_) => 4,
            Tag::Float(_) => 5,
            Tag::Double(_) => 6,
            Tag::ByteArray(_) => 7,
            Tag::String(_) => 8,
            Tag::List(_) => 9,
            Tag::Compound(_) => 10,
            Tag::IntArray(_) => 11,
            Tag::LongArray(_) => 12,
        }
    }

    /// Looks up a field of a compound.
    pub fn get(&self, key: &str) -> Option<&Tag> {
        match self {
            Tag::Compound(fields) => fields.iter().find(|(k, _)| k == key).map(|(_, v)| v),
            _ => None,
        }
    }

    /// Serialises as a named root tag (the form chunks and level.dat use).
    pub fn to_bytes(&self, name: &str) -> Vec<u8> {
        let mut out = Vec::with_capacity(4096);
        out.push(self.id());
        write_str(name, &mut out);
        self.write_payload(&mut out);
        out
    }

    fn write_payload(&self, out: &mut Vec<u8>) {
        match self {
            Tag::Byte(v) => out.push(*v as u8),
            Tag::Short(v) => out.extend_from_slice(&v.to_be_bytes()),
            Tag::Int(v) => out.extend_from_slice(&v.to_be_bytes()),
            Tag::Long(v) => out.extend_from_slice(&v.to_be_bytes()),
            Tag::Float(v) => out.extend_from_slice(&v.to_be_bytes()),
            Tag::Double(v) => out.extend_from_slice(&v.to_be_bytes()),
            Tag::ByteArray(v) => {
                out.extend_from_slice(&(v.len() as i32).to_be_bytes());
                out.extend_from_slice(v);
            }
            Tag::String(s) => write_str(s, out),
            Tag::List(items) => {
                out.push(items.first().map_or(0, Tag::id));
                out.extend_from_slice(&(items.len() as i32).to_be_bytes());
                for item in items {
                    item.write_payload(out);
                }
            }
            Tag::Compound(fields) => {
                for (k, v) in fields {
                    out.push(v.id());
                    write_str(k, out);
                    v.write_payload(out);
                }
                out.push(0);
            }
            Tag::IntArray(v) => {
                out.extend_from_slice(&(v.len() as i32).to_be_bytes());
                for x in v {
                    out.extend_from_slice(&x.to_be_bytes());
                }
            }
            Tag::LongArray(v) => {
                out.extend_from_slice(&(v.len() as i32).to_be_bytes());
                for x in v {
                    out.extend_from_slice(&x.to_be_bytes());
                }
            }
        }
    }

    /// Parses a named root tag, returning its name and value.
    pub fn from_bytes(buf: &[u8]) -> io::Result<(String, Tag)> {
        let mut r = Reader { buf, pos: 0 };
        let id = r.u8()?;
        let name = r.string()?;
        let tag = r.payload(id)?;
        Ok((name, tag))
    }
}

fn write_str(s: &str, out: &mut Vec<u8>) {
    out.extend_from_slice(&(s.len() as u16).to_be_bytes());
    out.extend_from_slice(s.as_bytes());
}

struct Reader<'a> {
    buf: &'a [u8],
    pos: usize,
}

impl Reader<'_> {
    fn take(&mut self, n: usize) -> io::Result<&[u8]> {
        let end = self.pos.checked_add(n).filter(|e| *e <= self.buf.len());
        let end = end.ok_or_else(|| io::Error::new(io::ErrorKind::UnexpectedEof, "truncated NBT"))?;
        let s = &self.buf[self.pos..end];
        self.pos = end;
        Ok(s)
    }
    fn u8(&mut self) -> io::Result<u8> {
        Ok(self.take(1)?[0])
    }
    fn i32(&mut self) -> io::Result<i32> {
        Ok(i32::from_be_bytes(self.take(4)?.try_into().unwrap()))
    }
    fn string(&mut self) -> io::Result<String> {
        let n = u16::from_be_bytes(self.take(2)?.try_into().unwrap()) as usize;
        Ok(String::from_utf8_lossy(self.take(n)?).into_owned())
    }
    fn payload(&mut self, id: u8) -> io::Result<Tag> {
        Ok(match id {
            1 => Tag::Byte(self.u8()? as i8),
            2 => Tag::Short(i16::from_be_bytes(self.take(2)?.try_into().unwrap())),
            3 => Tag::Int(self.i32()?),
            4 => Tag::Long(i64::from_be_bytes(self.take(8)?.try_into().unwrap())),
            5 => Tag::Float(f32::from_be_bytes(self.take(4)?.try_into().unwrap())),
            6 => Tag::Double(f64::from_be_bytes(self.take(8)?.try_into().unwrap())),
            7 => {
                let n = self.i32()?.max(0) as usize;
                Tag::ByteArray(self.take(n)?.to_vec())
            }
            8 => Tag::String(self.string()?),
            9 => {
                let et = self.u8()?;
                let n = self.i32()?.max(0) as usize;
                Tag::List((0..n).map(|_| self.payload(et)).collect::<io::Result<_>>()?)
            }
            10 => {
                let mut fields = Vec::new();
                loop {
                    let ct = self.u8()?;
                    if ct == 0 {
                        break;
                    }
                    let name = self.string()?;
                    fields.push((name, self.payload(ct)?));
                }
                Tag::Compound(fields)
            }
            11 => {
                let n = self.i32()?.max(0) as usize;
                Tag::IntArray((0..n).map(|_| self.i32()).collect::<io::Result<_>>()?)
            }
            12 => {
                let n = self.i32()?.max(0) as usize;
                let b = self.take(8 * n)?;
                Tag::LongArray(b.chunks(8).map(|c| i64::from_be_bytes(c.try_into().unwrap())).collect())
            }
            _ => return Err(io::Error::new(io::ErrorKind::InvalidData, format!("bad NBT tag id {id}"))),
        })
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn round_trip() {
        let t = compound([
            ("b", 1i8.into()),
            ("i", (-5i32).into()),
            ("l", 1i64.into()),
            ("s", "hello".into()),
            ("list", Tag::List(vec![compound([("Name", "minecraft:stone".into())])])),
            ("empty", Tag::List(vec![])),
            ("longs", Tag::LongArray(vec![1, -1, i64::MAX])),
        ]);
        let (name, back) = Tag::from_bytes(&t.to_bytes("root")).unwrap();
        assert_eq!(name, "root");
        assert_eq!(back, t);
    }
}

/// Reads the game's text form of NBT (SNBT, as `/data` and structure files write it): compounds,
/// lists, typed arrays (`[I; 1, 2]`), quoted or bare strings, numbers with their type's suffix
/// (`1b`, `2s`, `3L`, `4.5f`, `6.0d`; plain whole numbers are ints, others doubles), `true` and
/// `false` as bytes. None if it isn't well formed.
pub fn parse_snbt(text: &str) -> Option<Tag> {
    let mut p = Snbt { s: text.as_bytes(), i: 0 };
    let t = p.value()?;
    p.ws();
    (p.i == p.s.len()).then_some(t)
}

struct Snbt<'a> {
    s: &'a [u8],
    i: usize,
}

impl Snbt<'_> {
    fn ws(&mut self) {
        while self.i < self.s.len() && self.s[self.i].is_ascii_whitespace() {
            self.i += 1;
        }
    }

    fn peek(&mut self) -> Option<u8> {
        self.ws();
        self.s.get(self.i).copied()
    }

    fn eat(&mut self, c: u8) -> bool {
        if self.peek() == Some(c) {
            self.i += 1;
            true
        } else {
            false
        }
    }

    fn value(&mut self) -> Option<Tag> {
        match self.peek()? {
            b'{' => self.compound(),
            b'[' => self.list(),
            b'"' | b'\'' => self.quoted().map(Tag::String),
            _ => {
                let word = self.bare()?;
                Some(number(&word).unwrap_or(Tag::String(word)))
            }
        }
    }

    fn compound(&mut self) -> Option<Tag> {
        self.i += 1;
        let mut fields = Vec::new();
        if self.eat(b'}') {
            return Some(Tag::Compound(fields));
        }
        loop {
            let key = if matches!(self.peek()?, b'"' | b'\'') { self.quoted()? } else { self.bare()? };
            if !self.eat(b':') {
                return None;
            }
            fields.push((key, self.value()?));
            if self.eat(b',') {
                continue;
            }
            return self.eat(b'}').then_some(Tag::Compound(fields));
        }
    }

    fn list(&mut self) -> Option<Tag> {
        self.i += 1;
        // A typed array: [B; ...], [I; ...], [L; ...].
        let save = self.i;
        if let Some(kind) = self.peek().filter(|c| matches!(c, b'B' | b'I' | b'L')) {
            self.i += 1;
            if self.eat(b';') {
                let mut items = Vec::new();
                if !self.eat(b']') {
                    loop {
                        items.push(number(&self.bare()?)?);
                        if self.eat(b',') {
                            continue;
                        }
                        if !self.eat(b']') {
                            return None;
                        }
                        break;
                    }
                }
                let as_i64 = |t: &Tag| match t {
                    Tag::Byte(v) => Some(*v as i64),
                    Tag::Short(v) => Some(*v as i64),
                    Tag::Int(v) => Some(*v as i64),
                    Tag::Long(v) => Some(*v),
                    _ => None,
                };
                let vals: Option<Vec<i64>> = items.iter().map(as_i64).collect();
                let vals = vals?;
                return Some(match kind {
                    b'B' => Tag::ByteArray(vals.iter().map(|&v| v as u8).collect()),
                    b'I' => Tag::IntArray(vals.iter().map(|&v| v as i32).collect()),
                    _ => Tag::LongArray(vals),
                });
            }
            self.i = save;
        }
        let mut items = Vec::new();
        if self.eat(b']') {
            return Some(Tag::List(items));
        }
        loop {
            items.push(self.value()?);
            if self.eat(b',') {
                continue;
            }
            return self.eat(b']').then_some(Tag::List(items));
        }
    }

    fn quoted(&mut self) -> Option<String> {
        let q = self.s[self.i];
        self.i += 1;
        let mut out = Vec::new();
        while self.i < self.s.len() {
            let c = self.s[self.i];
            self.i += 1;
            if c == b'\\' {
                out.push(*self.s.get(self.i)?);
                self.i += 1;
            } else if c == q {
                return String::from_utf8(out).ok();
            } else {
                out.push(c);
            }
        }
        None
    }

    fn bare(&mut self) -> Option<String> {
        self.ws();
        let start = self.i;
        while self.i < self.s.len()
            && (self.s[self.i].is_ascii_alphanumeric() || matches!(self.s[self.i], b'_' | b'-' | b'.' | b'+'))
        {
            self.i += 1;
        }
        (self.i > start).then(|| String::from_utf8_lossy(&self.s[start..self.i]).into_owned())
    }
}

/// A bare word as a number of its suffix's type, or a byte for true and false.
fn number(w: &str) -> Option<Tag> {
    match w {
        "true" => return Some(Tag::Byte(1)),
        "false" => return Some(Tag::Byte(0)),
        _ => {}
    }
    let (body, suffix) = match w.chars().last()? {
        c if c.is_ascii_alphabetic() => (&w[..w.len() - 1], Some(c.to_ascii_lowercase())),
        _ => (w, None),
    };
    match suffix {
        Some('b') => body.parse::<i8>().ok().map(Tag::Byte),
        Some('s') => body.parse::<i16>().ok().map(Tag::Short),
        Some('l') => body.parse::<i64>().ok().map(Tag::Long),
        Some('f') => body.parse::<f32>().ok().map(Tag::Float),
        Some('d') => body.parse::<f64>().ok().map(Tag::Double),
        Some(_) => None,
        None if body.contains('.') || body.contains('e') || body.contains('E') => {
            body.parse::<f64>().ok().map(Tag::Double)
        }
        None => body.parse::<i32>().ok().map(Tag::Int),
    }
}

#[cfg(test)]
mod snbt_tests {
    use super::*;

    #[test]
    fn reads_the_marks_structures_carry() {
        let t = parse_snbt(r#"{LootTable:"minecraft:chests/shipwreck_map",LootTableSeed:42L}"#).unwrap();
        assert_eq!(t.get("LootTable"), Some(&Tag::String("minecraft:chests/shipwreck_map".into())));
        assert_eq!(t.get("LootTableSeed"), Some(&Tag::Long(42)));
        let sign = parse_snbt(r#"{front_text:{messages:["","Ghetarul de la","Scarisoara",""],color:"black",has_glowing_text:0b},is_waxed:1b}"#).unwrap();
        match sign.get("front_text").and_then(|f| f.get("messages")) {
            Some(Tag::List(lines)) => assert_eq!(lines[1], Tag::String("Ghetarul de la".into())),
            other => panic!("{other:?}"),
        }
        let e =
            parse_snbt("{PersistenceRequired:1b,Pos:[1.5d,2.0d,3.5d],UUID:[I;1,-2,3,4],Tags:[],Name:'x\\'y'}").unwrap();
        assert_eq!(e.get("UUID"), Some(&Tag::IntArray(vec![1, -2, 3, 4])));
        assert_eq!(e.get("Pos"), Some(&Tag::List(vec![Tag::Double(1.5), Tag::Double(2.0), Tag::Double(3.5)])));
        assert_eq!(e.get("Name"), Some(&Tag::String("x'y".into())));
        assert!(parse_snbt("{a:1,").is_none());
    }
}
