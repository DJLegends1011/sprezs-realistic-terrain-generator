"""Writes the third-party notices: the libraries built into what is shipped, each with its licence's
text, which their licences ask to travel with every copy.

* THIRD-PARTY-NOTICES.txt, at the repository's root: the terrain generator's native library (the
  Rust crates mc-native links, on Windows and Linux, and Rust's standard library). The mods' jars
  carry it (mod/build.gradle).
* tuner/THIRD-PARTY-NOTICES.txt: the tuner. Its program (the Rust crates it links on Windows and
  Linux, Rust's standard library and, on Windows, Microsoft's WebView2 loader) and its page (the
  npm packages bundled into it, and the few lines Vite adds). Its release zip carries it, with the
  licence's text (tuner/scripts/build_release.py).

Run it after changing the crates' or the tuner's dependencies, Cargo.lock or the tuner's
package-lock.json, from anywhere, with the tuner's packages installed (`npm ci` in tuner/):
    python -I mod/tools/notices.py
It reads only what Cargo and npm have already downloaded (cargo metadata, offline)."""
import json, os, subprocess, sys

ROOT = os.path.normpath(os.path.join(os.path.dirname(os.path.abspath(__file__)), '..', '..'))
TUNER = os.path.join(ROOT, 'tuner')
TARGETS = ['x86_64-pc-windows-msvc', 'x86_64-unknown-linux-gnu']
OURS = {'terrain-core', 'mc-export', 'mc-native', 'tuner'}
# Where a library offers a choice, the licence taken: the first of these whose text it carries.
# MIT's text is the shortest to carry.
PREFERRED = ['MIT', 'Apache-2.0', 'BSD-3-Clause', 'Zlib', '0BSD', 'Unlicense', 'Unicode-3.0', 'MPL-2.0', 'CC0-1.0']
# Phrases each licence's text has, to tell which licence a file holds (compared with its case and
# spacing evened out), so a file is never shown under a licence it isn't.
SIGNS = {
    'MIT': ['permission is hereby granted, free of charge', 'the above copyright notice and this permission notice'],
    'Apache-2.0': ['apache license', 'version 2.0', 'terms and conditions for use, reproduction, and distribution'],
    'BSD-3-Clause': ['redistribution and use in source and binary forms', 'neither the name'],
    'Zlib': ['altered source versions must be plainly marked'],
    '0BSD': ['permission to use, copy, modify, and/or distribute this software for any purpose'],
    'Unlicense': ['this is free and unencumbered software released into the public domain'],
    'Unicode-3.0': ['unicode license v3'],
    'MPL-2.0': ['mozilla public license version 2.0'],
    'CC0-1.0': ['cc0 1.0 universal'],
}
# The files tried first for each licence, in order, before any other file whose name says licence.
NAMES = {
    'MIT': ['license-mit', 'license-mit.md', 'license-mit.txt', 'license', 'license.md', 'license.txt', 'copying'],
    'Apache-2.0': ['license-apache', 'license-apache-2.0', 'license-apache.md', 'license'],
    'Zlib': ['license-zlib', 'license-zlib.md', 'license'],
    '0BSD': ['license-0bsd', 'license-0bsd.md', 'license'],
    'Unlicense': ['unlicense', 'license'],
}

RUST_STD = """Rust's standard library (core, alloc, std), built into every Rust program
MIT License
Copyright (c) The Rust Project Contributors

Permission is hereby granted, free of charge, to any person obtaining a copy of this software and
associated documentation files (the "Software"), to deal in the Software without restriction,
including without limitation the rights to use, copy, modify, merge, publish, distribute,
sublicense, and/or sell copies of the Software, and to permit persons to whom the Software is
furnished to do so, subject to the following conditions:

The above copyright notice and this permission notice shall be included in all copies or
substantial portions of the Software.

THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR IMPLIED, INCLUDING BUT
NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY, FITNESS FOR A PARTICULAR PURPOSE AND
NONINFRINGEMENT. IN NO EVENT SHALL THE AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES
OR OTHER LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM, OUT OF OR IN
CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN THE SOFTWARE.
"""

# On Windows, webview2-com-sys links Microsoft's WebView2 loader (WebView2LoaderStatic.lib, from the
# WebView2 SDK) into the tuner. The crate carries the SDK's files but not its licence: this is the
# licence nuget.org gives for that SDK version. When webview2-com-sys changes, see which SDK it
# carries (its CHANGELOG.md) and update both.
WEBVIEW2_CRATE = ('webview2-com-sys', '0.38.2')
WEBVIEW2 = """Microsoft.Web.WebView2 1.0.3650.58, Microsoft's WebView2 loader, which webview2-com-sys links into the tuner on Windows
(https://www.nuget.org/packages/Microsoft.Web.WebView2/1.0.3650.58/License)

Copyright (C) Microsoft Corporation. All rights reserved.

Redistribution and use in source and binary forms, with or without
modification, are permitted provided that the following conditions are
met:

   * Redistributions of source code must retain the above copyright
notice, this list of conditions and the following disclaimer.
   * Redistributions in binary form must reproduce the above
copyright notice, this list of conditions and the following disclaimer
in the documentation and/or other materials provided with the
distribution.
   * The name of Microsoft Corporation, or the names of its contributors
may not be used to endorse or promote products derived from this
software without specific prior written permission.

THIS SOFTWARE IS PROVIDED BY THE COPYRIGHT HOLDERS AND CONTRIBUTORS
"AS IS" AND ANY EXPRESS OR IMPLIED WARRANTIES, INCLUDING, BUT NOT
LIMITED TO, THE IMPLIED WARRANTIES OF MERCHANTABILITY AND FITNESS FOR
A PARTICULAR PURPOSE ARE DISCLAIMED. IN NO EVENT SHALL THE COPYRIGHT
OWNER OR CONTRIBUTORS BE LIABLE FOR ANY DIRECT, INDIRECT, INCIDENTAL,
SPECIAL, EXEMPLARY, OR CONSEQUENTIAL DAMAGES (INCLUDING, BUT NOT
LIMITED TO, PROCUREMENT OF SUBSTITUTE GOODS OR SERVICES; LOSS OF USE,
DATA, OR PROFITS; OR BUSINESS INTERRUPTION) HOWEVER CAUSED AND ON ANY
THEORY OF LIABILITY, WHETHER IN CONTRACT, STRICT LIABILITY, OR TORT
(INCLUDING NEGLIGENCE OR OTHERWISE) ARISING IN ANY WAY OUT OF THE USE
OF THIS SOFTWARE, EVEN IF ADVISED OF THE POSSIBILITY OF SUCH DAMAGE.
"""

# The licence of a repository whose crates are published without a copy of it, and without authors
# to put under MIT's text: the repository's own file (its main branch; its release tags have none).
FROM_REPOSITORY = {
    'https://github.com/wravery/webview2-rs': ('MIT', """MIT License

Copyright (c) 2021 Bill Avery

Permission is hereby granted, free of charge, to any person obtaining a copy
of this software and associated documentation files (the "Software"), to deal
in the Software without restriction, including without limitation the rights
to use, copy, modify, merge, publish, distribute, sublicense, and/or sell
copies of the Software, and to permit persons to whom the Software is
furnished to do so, subject to the following conditions:

The above copyright notice and this permission notice shall be included in all
copies or substantial portions of the Software.

THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER
LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM,
OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN THE
SOFTWARE."""),
}

# Packages the tuner's page holds code of without depending on them, and what of theirs it holds:
# Vite's build adds its module-preload polyfill to the page.
INTO_PAGE = {'vite': 'The page holds only its module-preload polyfill, which Vite\'s build adds.'}
# Where a package's licence file goes on to list the licences of what the package itself bundles
# (none of which is in the page), the list starts here.
BUNDLED_LIST = '\n# Licenses of bundled dependencies'

GENERATOR_INTRO = ('Third-party notices\n\nThe terrain generator inside these jars (natives/) is built from this repository\'s own code and the\n'
                   'libraries below, under their licences. Where a library offers a choice, it is used under the licence named.\n')
TUNER_INTRO = ('Third-party notices\n\nThe tuner is built from this repository\'s own code, which is under the GNU Lesser General Public\n'
               'License version 3 (COPYING.LESSER and COPYING, beside this file), and the libraries below, under their\n'
               'licences. Where a library offers a choice, it is used under the licence named. The program holds the Rust\n'
               'libraries, Rust\'s standard library and, on Windows, Microsoft\'s WebView2 loader; its page holds the\n'
               'JavaScript packages at the end.\n')


def linked(package):
    """The crates `package` links on any of TARGETS (not proc-macros or build tools): name, version."""
    found = set()
    for target in TARGETS:
        out = subprocess.run(['cargo', 'tree', '--offline', '-p', package, '-e', 'normal,no-proc-macro', '--prefix', 'none',
                              '--target', target, '-f', '{p}'], cwd=ROOT, capture_output=True, text=True, encoding='utf-8', check=True).stdout
        for line in out.splitlines():
            parts = line.replace(' (*)', '').split()
            if len(parts) >= 2 and parts[0] not in OURS:
                found.add((parts[0], parts[1].lstrip('v')))
    return sorted(found)


def terms(expression):
    """A licence expression ("MIT OR Apache-2.0", "MIT/Apache-2.0", "(MIT OR Apache-2.0) AND
    Unicode-3.0") as the licences that must all be kept, each a list of the choices for it."""
    names = expression.replace('(', ' ( ').replace(')', ' ) ').replace('/', ' OR ').split()
    parts, depth, current = [], 0, []
    for n in names:
        depth += (n == '(') - (n == ')')
        if n == 'AND' and depth == 0:
            parts.append(current)
            current = []
        elif n not in ('(', ')', 'OR'):
            current.append(n)
    parts.append(current)
    if not all(parts):
        sys.exit(f'can\'t read the licence expression "{expression}"')
    return parts


def holds(text, licence):
    """Whether a file's text is that licence's."""
    flat = ' '.join(text.lower().split())
    return all(sign in flat for sign in SIGNS[licence])


def read(path):
    """A text file's contents, without the blank lines round them."""
    return open(path, encoding='utf-8', errors='replace').read().strip()


def licence_file(directory, licence):
    """The text of the file in `directory` that holds `licence`: the usual names first, then any
    other file whose name says licence or copying. None if there is none."""
    files = {f.lower(): f for f in os.listdir(directory)}
    others = sorted(f for f in files if f.startswith(('licen', 'copying', 'unlicense')))
    for name in NAMES.get(licence, []) + others:
        if name in files and holds(read(os.path.join(directory, files[name])), licence):
            return read(os.path.join(directory, files[name]))
    return None


def notice_file(directory):
    """An Apache-licensed library's NOTICE file, which that licence asks to be passed on, if it has one."""
    for f in sorted(os.listdir(directory)):
        if f.lower() in ('notice', 'notice.txt', 'notice.md'):
            return read(os.path.join(directory, f))
    return None


def mit_by_authors(package):
    """MIT's text under the crate's authors' names, with any COPYRIGHT file it has, for a crate under
    MIT that carries no copy of it; None without authors."""
    if not package.get('authors'):
        return None
    directory = os.path.dirname(package['manifest_path'])
    holders = ', '.join(a.split(' <')[0] for a in package['authors'])
    text = RUST_STD.split('\n', 1)[1].replace('The Rust Project Contributors', holders).strip()
    # (And the copyright statement it carries for code taken from elsewhere.)
    for f in sorted(os.listdir(directory)):
        if f.lower().startswith('copyright'):
            text += '\n\n' + read(os.path.join(directory, f))
    return text


# The libraries no licence text was found for, to name them all at once.
MISSING = []


def elsewhere(package, licence):
    """A crate's text of `licence` where it carries none: its repository's (FROM_REPOSITORY), else
    for MIT the licence under its authors' names."""
    known = FROM_REPOSITORY.get(package.get('repository'))
    if known and known[0] == licence:
        return known[1]
    return mit_by_authors(package) if licence == 'MIT' else None


def texts(name, expression, directories, fallback=None):
    """The licences taken from `expression` and their texts, from the first of `directories` that
    carries each (the library's own folder, then others of the same source). `fallback(licence)`
    may supply a text where none is carried. Where nothing does, the library goes on MISSING."""
    taken, found = [], []
    for choices in terms(expression):
        best = None
        for licence in (p for p in PREFERRED if p in choices):
            text = next((t for t in (licence_file(d, licence) for d in directories) if t), None)
            if text:
                best = (licence, text)
                break
        if best is None and fallback:
            best = next(((l, t) for l in PREFERRED if l in choices for t in [fallback(l)] if t), None)
        if best is None:
            MISSING.append(f'{name} ("{expression}")')
            return [], []
        licence, text = best
        if licence == 'Apache-2.0':
            notice = next((n for n in (notice_file(d) for d in directories) if n), None)
            if notice:
                text += '\n\n' + notice
        taken.append(licence)
        found.append(text)
    return taken, found


def entry(name, version, taken, found, link=None, source=None, note=None):
    """One library's part of a notices file."""
    head = f'{"=" * 78}\n{name} {version}, {" AND ".join(taken)}' + (f' ({link})' if link else '') + (f'\n{note}' if note else '')
    body = '\n\n'.join(found)
    if 'MPL-2.0' in taken:
        # (That licence asks for the way to its source code to be given.)
        body += f'\n\nIts source code: {source}'
    return f'{head}\n\n{body}\n'


def crate_entries(crates, packages):
    """The notices of `crates` (name, version)."""
    parts = []
    for name, version in crates:
        p = packages[(name, version)]
        own = os.path.dirname(p['manifest_path'])
        # A crate published without its licence's file: another crate of the same repository may carry it.
        siblings = [os.path.dirname(q['manifest_path']) for q in packages.values()
                    if p.get('repository') and q.get('repository') == p['repository'] and q is not p]
        taken, found = texts(f'{name} {version}', p['license'] or '', [own] + sorted(siblings), lambda licence: elsewhere(p, licence))
        parts.append(entry(name, version, taken, found, p.get('repository'), f'https://crates.io/crates/{name}/{version}'))
    return parts


def page_entries():
    """The notices of the npm packages whose code is in the tuner's page: its dependencies and theirs
    (not its devDependencies), as package-lock.json has them, read from tuner/node_modules."""
    lock = json.load(open(os.path.join(TUNER, 'package-lock.json'), encoding='utf-8'))['packages']
    wanted = [(path, info) for path, info in lock.items() if path.startswith('node_modules/') and not info.get('dev')]
    wanted += [(f'node_modules/{name}', lock[f'node_modules/{name}']) for name in INTO_PAGE]
    parts = []
    for path, info in sorted(wanted, key=lambda w: w[0]):
        name = path.split('node_modules/')[-1]
        directory = os.path.join(TUNER, *path.split('/'))
        installed = os.path.join(directory, 'package.json')
        if not os.path.exists(installed) or json.load(open(installed, encoding='utf-8'))['version'] != info['version']:
            sys.exit(f'tuner/node_modules doesn\'t hold {name} {info["version"]} as package-lock.json says: run `npm ci` in tuner/')
        taken, found = texts(f'{name} {info["version"]}', info.get('license') or '', [directory])
        found = [t.split(BUNDLED_LIST)[0].strip() for t in found]
        parts.append(entry(name, info['version'], taken, found, f'https://www.npmjs.com/package/{name}/v/{info["version"]}',
                           note=INTO_PAGE.get(name)))
    return parts


def write(path, parts):
    with open(path, 'w', encoding='utf-8', newline='\n') as f:
        f.write('\n'.join(parts))


def main():
    meta = json.loads(subprocess.run(['cargo', 'metadata', '--offline', '--format-version', '1'], cwd=ROOT, capture_output=True, text=True, encoding='utf-8',
                                     check=True).stdout)
    packages = {(p['name'], p['version']): p for p in meta['packages']}

    generator = crate_entries(linked('mc-native'), packages)
    if MISSING:
        sys.exit('no licence text found for: ' + ', '.join(MISSING))
    write(os.path.join(ROOT, 'THIRD-PARTY-NOTICES.txt'), [GENERATOR_INTRO, *generator, f'{"=" * 78}\n{RUST_STD}'])
    print(f'{len(generator)} libraries and Rust\'s standard library in THIRD-PARTY-NOTICES.txt')

    tuner = linked('tuner')
    if WEBVIEW2_CRATE not in tuner:
        sys.exit(f'the tuner no longer links {" ".join(WEBVIEW2_CRATE)}: see which WebView2 SDK it carries now, and update WEBVIEW2')
    program = crate_entries(tuner, packages)
    page = page_entries()
    if MISSING:
        sys.exit('no licence text found for: ' + ', '.join(MISSING))
    write(os.path.join(TUNER, 'THIRD-PARTY-NOTICES.txt'),
          [TUNER_INTRO, *program, f'{"=" * 78}\n{RUST_STD}', f'{"=" * 78}\n{WEBVIEW2}', *page])
    print(f'{len(program)} libraries, Rust\'s standard library, the WebView2 loader and {len(page)} packages in tuner/THIRD-PARTY-NOTICES.txt')


if __name__ == '__main__':
    main()
