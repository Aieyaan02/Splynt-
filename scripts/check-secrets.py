#!/usr/bin/env python3
"""Scan repository text without printing secret values."""
import re
import subprocess
import sys
from pathlib import Path

PATTERNS = [
    r'-----BEGIN (?:RSA |EC |OPENSSH |ENCRYPTED |DSA )?PRIVATE KEY-----',
    r'\b(?:gh[pousr]_[A-Za-z0-9]{30,}|github_pat_[A-Za-z0-9_]{40,})\b',
    r'\bsk-(?:proj-|svcacct-)?[A-Za-z0-9_-]{32,}\b',
    r'\bxkeysib-[A-Za-z0-9-]{40,}\b',
    r'\b(?:AKIA|ASIA)[0-9A-Z]{16}\b',
    r'\bxox[baprs]-[0-9A-Za-z-]{16,}\b',
    r'\b(?:sk|rk)_live_[A-Za-z0-9]{16,}\b',
    r'postgres(?:ql)?://[^\s:/<>]+:[^\s@<>]+@[^\s]*neon\.tech',
]
compiled = [re.compile(pattern) for pattern in PATTERNS]
def git(*args):
    return subprocess.check_output(['git', *args])

def scan(label, content):
    text = content.decode('utf-8', errors='replace')
    return [f'{label}:{number}: suspected credential (value redacted)'
            for number, line in enumerate(text.splitlines(), 1)
            if any(pattern.search(line) for pattern in compiled)]

findings = []
if '--history' in sys.argv:
    seen = set()
    for entry in git('rev-list', '--objects', '--all').decode().splitlines():
        oid, _, path = entry.partition(' ')
        if oid in seen or not path:
            continue
        seen.add(oid)
        if git('cat-file', '-t', oid).strip() == b'blob':
            findings.extend(scan(f'{oid[:12]}:{path}', git('cat-file', 'blob', oid)))
else:
    paths = ['ls-files', '-z']
    if '--worktree' in sys.argv:
        paths.extend(['--cached', '--others', '--exclude-standard', '--deduplicate'])
    for path in git(*paths).decode().split('\0'):
        file = Path(path)
        if path and not file.is_symlink() and file.is_file():
            if file.name.startswith('.env') and file.name != '.env.example':
                findings.append(f'{path}: environment file must not be tracked')
            findings.extend(scan(path, file.read_bytes()))
print('\n'.join(findings) if findings else 'No known credential patterns found. This is not a guarantee against every secret format.')
sys.exit(bool(findings))
