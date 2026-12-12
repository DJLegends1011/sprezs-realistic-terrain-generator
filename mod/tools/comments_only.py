#!/usr/bin/env python3
"""Checks that a change touched comments and layout only.

    python mod/tools/comments_only.py [--base REF] [PATH ...]

Compares each changed Rust and Java file with the same file at REF (default HEAD) after taking
out comments and white space: what is left is the code, token by token, and it must be the same.
So a change that says it only rewrites comments, or only reformats, can prove it, and a reviewer
doesn't have to read every line to believe it.

With no PATH it checks every .rs and .java file that differs from REF (new and deleted files
count as differences), and lists every other changed file, which it can't vouch for: those make
it fail too, so read them. Exits 1 if any file's code differs.

Java turns \\uXXXX escapes into characters before anything else, even inside comments (a \\u000a
ends a // comment), so they are turned first here too. Only spaces, tabs, form feeds and line
ends are white space; any other character is code, and an invisible formatting character added
anywhere, comments included (they can make code read differently from what it is), counts as a
difference.

Doc comments count as comments. In Rust they can hold examples that `cargo test` runs, so run the
tests as well.
"""
import argparse
import re
import subprocess
import sys
import unicodedata

WHITE = ' \t\n\r\f'
# A Unicode escape as Java reads it: a backslash not itself escaped, one or more u, four hex digits.
JAVA_ESCAPE = re.compile(r'(?<!\\)((?:\\\\)*)\\u+([0-9a-fA-F]{4})')


def java_source(text):
    """Java source as the compiler sees it, its Unicode escapes turned into characters."""
    return JAVA_ESCAPE.sub(lambda m: m.group(1) + chr(int(m.group(2), 16)), text)


def hidden(text):
    """How many invisible formatting characters (bidi controls, zero-width ones) the text holds."""
    return sum(1 for c in text if unicodedata.category(c) == 'Cf')


def tokens(text, rust):
    """The code's tokens: words, numbers, literals whole, and every other character by itself."""
    out = []
    i, n = 0, len(text)
    while i < n:
        c = text[i]
        if c in WHITE:
            i += 1
        elif text.startswith('//', i):
            end = text.find('\n', i)
            i = n if end < 0 else end
        elif text.startswith('/*', i):
            # Rust's block comments nest; Java's end at the first */.
            depth, i = 1, i + 2
            while i < n and depth:
                if rust and text.startswith('/*', i):
                    depth, i = depth + 1, i + 2
                elif text.startswith('*/', i):
                    depth, i = depth - 1, i + 2
                else:
                    i += 1
        elif rust and c in 'rb' and raw_string(text, i) is not None:
            end = raw_string(text, i)
            out.append(text[i:end])
            i = end
        elif not rust and text.startswith('"""', i):
            end = text.find('"""', i + 3)
            end = n if end < 0 else end + 3
            out.append(text[i:end])
            i = end
        elif c == '"':
            end = quoted(text, i, '"')
            out.append(text[i:end])
            i = end
        elif c == "'":
            # A character ('a', '\n'), or in Rust a lifetime or label ('a).
            if i + 1 < n and text[i + 1] == '\\':
                end = quoted(text, i, "'")
            elif i + 2 < n and text[i + 2] == "'":
                end = i + 3
            else:
                end = i + 1
            out.append(text[i:end])
            i = end
        elif c.isalnum() or c == '_':
            end = i
            while end < n and (text[end].isalnum() or text[end] == '_'):
                end += 1
            out.append(text[i:end])
            i = end
        else:
            out.append(c)
            i += 1
    return out


def quoted(text, i, quote):
    """The end of the literal opening at i, past its closing quote."""
    j = i + 1
    while j < len(text) and text[j] != quote:
        j += 2 if text[j] == '\\' else 1
    return min(len(text), j + 1)


def raw_string(text, i):
    """The end of the Rust raw string (r"..", r#".."#, br#".."#) opening at i, or None if none opens there."""
    j = i
    if text.startswith('br', j):
        j += 2
    elif text.startswith('r', j):
        j += 1
    else:
        return None
    if i > 0 and (text[i - 1].isalnum() or text[i - 1] == '_'):
        return None
    hashes = 0
    while j < len(text) and text[j] == '#':
        hashes, j = hashes + 1, j + 1
    if j >= len(text) or text[j] != '"':
        return None
    end = text.find('"' + '#' * hashes, j + 1)
    return len(text) if end < 0 else end + 1 + hashes


def git(*args):
    return subprocess.run(['git', *args], capture_output=True, text=True, encoding='utf-8', errors='replace')


def main():
    parser = argparse.ArgumentParser(description=__doc__.split('\n')[0])
    parser.add_argument('--base', default='HEAD', help='the commit to compare with (default HEAD)')
    parser.add_argument('paths', nargs='*', help='files to check (default: every changed .rs and .java file)')
    args = parser.parse_args()

    top = git('rev-parse', '--show-toplevel').stdout.strip()
    paths = args.paths
    others = []
    if not paths:
        changed = git('-C', top, 'diff', '--name-only', args.base).stdout.split('\n')
        new = git('-C', top, 'ls-files', '--others', '--exclude-standard').stdout.split('\n')
        every = [p for p in changed + new if p]
        paths = [p for p in every if p.endswith(('.rs', '.java'))]
        others = [p for p in every if not p.endswith(('.rs', '.java'))]

    differ = 0
    for path in others:
        print(f'{path}: changed, and not Rust or Java: read it')
        differ += 1
    for path in paths:
        rust = path.endswith('.rs')
        was = git('-C', top, 'show', f'{args.base}:{path}')
        try:
            with open(f'{top}/{path}', encoding='utf-8') as f:
                now = f.read()
        except FileNotFoundError:
            now = None
        if was.returncode != 0 or now is None:
            print(f'{path}: {"new" if now is not None else "deleted"}')
            differ += 1
            continue
        before, after = (was.stdout, now) if rust else (java_source(was.stdout), java_source(now))
        if hidden(after) > hidden(before):
            print(f'{path}: an invisible formatting character was added (it can make the code read differently from what it is)')
            differ += 1
            continue
        a, b = tokens(before, rust), tokens(after, rust)
        if a != b:
            k = next((k for k, (x, y) in enumerate(zip(a, b)) if x != y), min(len(a), len(b)))
            print(f'{path}: the code differs from token {k}')
            print(f'    was: {" ".join(a[max(0, k - 6):k + 8])}')
            print(f'    now: {" ".join(b[max(0, k - 6):k + 8])}')
            differ += 1
    print(f'{len(paths) + len(others)} files changed, {differ} not shown to be comments and layout only' if differ
          else f'{len(paths)} files checked: comments and layout only')
    return 1 if differ else 0


if __name__ == '__main__':
    sys.exit(main())
