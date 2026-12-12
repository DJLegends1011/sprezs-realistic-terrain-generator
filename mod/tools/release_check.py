"""Checks what is about to be published, jars and the tuner's program and zip: that nothing in them
names the computer they were built on (a user's folder, on Windows, macOS, Linux or WSL, the user
name, the computer's name), nor anything in the private list of names. Rust programs and libraries
keep the paths of their sources unless built for release: build_release_native.py and
build-linux-native.sh for the generator's library, whose release build (./gradlew build -Prelease)
takes only those and refuses one that names this computer, and tuner/scripts/build_release.py for
the tuner, which runs these checks itself.

    python -I mod/tools/release_check.py [file...]

A file may be a jar or a zip (every file in it is looked at, and jars and zips in it too), any other
file (a program, a library: its bytes), or a folder (every file in it). With none named, the jars
the builds just made (mod/*/build/libs, farview/*/build/libs). Says which file, and which file in
it, never what was found, so the output can be shared.

The private list holds what this computer can't know is private: other names and handles you go
by, email addresses, names of other computers you build on. One a line (# starts a comment), in
the file SRTG_PRIVATE_NAMES names, else ~/.config/srtg/private-names.txt. Keep it out of the
repository: the point of it is that it names you. Your git identity isn't looked for unless it's
in the list, since a public persona's name is in every jar."""
import glob
import io
import os
import re
import socket
import sys
import zipfile

ROOT = os.path.normpath(os.path.join(os.path.dirname(os.path.abspath(__file__)), '..', '..'))


def private_list():
    """The private list's file, and whether it is there."""
    path = os.environ.get('SRTG_PRIVATE_NAMES') or os.path.join(os.path.expanduser('~'), '.config', 'srtg', 'private-names.txt')
    return path, os.path.isfile(path)


def needles():
    """What mustn't be in a jar, as lower-case bytes: this computer's user folder in each form a
    build may write it, the user name, the computer's name, and every line of the private list;
    each also with its backslashes doubled (as escaped in a string), and in UTF-16."""
    home = os.path.expanduser('~')
    user = os.path.basename(home.rstrip('\\/'))
    names = {home, home.replace('\\', '/'), f'\\users\\{user}', f'/users/{user}', f'/home/{user}', f'/mnt/c/users/{user}', user,
             socket.gethostname()}
    path, there = private_list()
    if there:
        with open(path, encoding='utf-8') as f:
            names |= {line.strip() for line in f if line.strip() and not line.strip().startswith('#')}
    out = set()
    for n in names:
        if len(n) < 4:
            continue
        for v in {n.lower(), n.lower().replace('\\', '\\\\')}:
            out.add(v.encode('utf-8'))
            out.add(v.encode('utf-16-le'))
    return out


ARCHIVES = ('.jar', '.zip')
CONTENTS = '(its contents)'


def holds(data, what):
    """Whether bytes hold any of what (lower-case needles)."""
    data = data.lower()
    return any(n in data for n in what)


def check(path, what):
    """What in a file holds any of what: for a jar or zip, the files in it whose names or contents do
    (jars and zips in it looked into too); for a folder, the files in it that do; for any other
    file, the file itself."""
    bad = []

    def look(z, prefix):
        if z.comment and holds(z.comment, what):
            bad.append(prefix + '(the archive\'s comment)')
        for name in z.namelist():
            data = z.read(name)
            if holds(data, what) or holds(name.encode('utf-8'), what):
                bad.append(prefix + name)
            if name.lower().endswith(ARCHIVES):
                look(zipfile.ZipFile(io.BytesIO(data)), prefix + name + '!/')

    if os.path.isdir(path):
        for folder, _, files in sorted(os.walk(path)):
            for f in sorted(files):
                name = os.path.relpath(os.path.join(folder, f), path).replace('\\', '/')
                if holds(name.encode('utf-8'), what):
                    bad.append(name + ' (its name)')
                bad += [name if b == CONTENTS else f'{name}!/{b}' for b in check(os.path.join(folder, f), what)]
    elif path.lower().endswith(ARCHIVES):
        with zipfile.ZipFile(path) as z:
            look(z, '')
    else:
        with open(path, 'rb') as f:
            if holds(f.read(), what):
                bad.append(CONTENTS)
    return bad


def main():
    files = sys.argv[1:] or sorted(j for pattern in ('mod/*/build/libs/*.jar', 'farview/*/build/libs/*.jar')
                                   for j in glob.glob(os.path.join(ROOT, pattern)) if not re.search(r'-(sources|dev)\.jar$|[\\/]common[\\/]', j))
    if not files:
        sys.exit('no jars: build them first (./gradlew build -Prelease in mod/)')
    path, there = private_list()
    if not there:
        print(f'note: no private list ({path}): only this computer\'s folder, user name and name are looked for. '
              f'Put your other names and email addresses there, one a line.')
    what = needles()
    failed = False
    for file in files:
        bad = check(file, what)
        print(f'{"FAIL" if bad else "ok  "} {shown(file)}')
        for b in bad:
            print(f'       names this computer or a private name: {b}')
        failed = failed or bool(bad)
    if failed:
        sys.exit('Don\'t publish these. Build the libraries with build_release_native.py and build-linux-native.sh, then the jars '
                 'with ./gradlew build -Prelease; the tuner with tuner/scripts/build_release.py.')


def shown(path):
    """A path as the output names it: from the repository's root when it is inside it, else by its
    name alone, so that the output names no folder of this computer's."""
    full = os.path.abspath(path)
    try:
        rel = os.path.relpath(full, ROOT)
    except ValueError:  # another drive
        rel = '..'
    return os.path.basename(full) if rel.startswith('..') else rel


if __name__ == '__main__':
    main()
