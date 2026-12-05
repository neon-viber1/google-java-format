"""Tests for git-google-java-format."""

import os
import shutil
import subprocess
import sys
import tempfile
import unittest
from importlib.machinery import SourceFileLoader

HERE = os.path.dirname(os.path.abspath(__file__))
SCRIPT = os.path.join(HERE, 'git-google-java-format')
gjf = SourceFileLoader('git_google_java_format', SCRIPT).load_module()

SAMPLE = """\
diff --git a/Foo.java b/Foo.java
--- a/Foo.java
+++ b/Foo.java
@@ -3 +3,2 @@ class Foo {
-a
+b
+c
@@ -7,2 +6,0 @@ class Foo {
-x
-y
@@ -10 +9 @@ class Foo {
-p
+q
diff --git a/README.md b/README.md
--- a/README.md
+++ b/README.md
@@ -1 +1 @@
-a
+b
diff --git a/Gone.java b/Gone.java
--- a/Gone.java
+++ /dev/null
@@ -1,2 +0,0 @@
-a
-b
"""

FAKE = """\
#!%s
import sys
with open(sys.argv[0] + '.log', 'a') as f:
  f.write(' '.join(sys.argv[1:]) + '\\n')
if '--fail' in sys.argv[0]:
  sys.exit(3)
if '-i' not in sys.argv:
  print(open(sys.argv[-1]).read().upper(), end='')
""" % sys.executable


class ParseDiffTest(unittest.TestCase):

  def test_parse(self):
    result = gjf.parse_diff(SAMPLE.splitlines(), ['java'])
    self.assertEqual(
        {'Foo.java': ['--lines', '3:4', '--lines', '9:9']}, result)

  def test_single_line(self):
    d = '+++ b/A.java\n@@ -1 +1 @@\n'.splitlines()
    self.assertEqual({'A.java': ['--lines', '1:1']},
                     gjf.parse_diff(d, ['java']))

  def test_extensions(self):
    d = '+++ b/A.txt\n@@ -1 +1 @@\n'.splitlines()
    self.assertEqual({'A.txt': ['--lines', '1:1']}, gjf.parse_diff(d, ['txt']))
    self.assertEqual({}, gjf.parse_diff(d, ['java']))


@unittest.skipIf(shutil.which('git') is None, 'git not available')
class GitTest(unittest.TestCase):

  def setUp(self):
    self.dir = tempfile.mkdtemp()
    self.addCleanup(shutil.rmtree, self.dir)
    self.repo = os.path.join(self.dir, 'repo')
    os.mkdir(self.repo)
    self.git('init', '-q')
    self.git('config', 'user.name', 'T')
    self.git('config', 'user.email', 't@example.com')
    self.git('config', 'commit.gpgsign', 'false')
    self.fake = os.path.join(self.dir, 'fake')
    with open(self.fake, 'w') as f:
      f.write(FAKE)
    os.chmod(self.fake, 0o755)
    self.write('A.java', 'a\nb\nc\nd\n')
    self.write('B.java', 'a\nb\n')
    self.git('add', '.')
    self.git('commit', '-q', '-m', 'one')

  def git(self, *a):
    subprocess.check_call(['git'] + list(a), cwd=self.repo)

  def write(self, name, text):
    p = os.path.join(self.repo, name)
    os.makedirs(os.path.dirname(p), exist_ok=True)
    with open(p, 'w') as f:
      f.write(text)

  def run_script(self, *a, cwd=None):
    return subprocess.run(
        [sys.executable, SCRIPT, '-b', self.fake] + list(a),
        cwd=cwd or self.repo, stdout=subprocess.PIPE, stderr=subprocess.PIPE,
        universal_newlines=True)

  def log(self):
    try:
      with open(self.fake + '.log') as f:
        return f.read().splitlines()
    except IOError:
      return []

  def test_working_tree(self):
    self.write('A.java', 'a\nb\nX\nd\n')
    r = self.run_script()
    self.assertEqual(0, r.returncode, r.stderr)
    a = os.path.join(os.path.realpath(self.repo), 'A.java')
    self.assertEqual(['-i --lines 3:3 ' + a], self.log())

  def test_previous_commit(self):
    self.write('B.java', 'a\nY\n')
    self.git('commit', '-q', '-am', 'two')
    self.assertEqual(0, self.run_script().returncode)
    self.assertEqual([], self.log())
    r = self.run_script('HEAD~1')
    self.assertEqual(0, r.returncode, r.stderr)
    self.assertEqual(1, len(self.log()))
    self.assertIn('--lines 2:2', self.log()[0])

  def test_paths(self):
    self.write('A.java', 'X\nb\nc\nd\n')
    self.write('sub/B.java', 'X\n')
    self.git('add', '-N', 'sub/B.java')
    r = self.run_script('--', 'sub', cwd=self.repo)
    self.assertEqual(0, r.returncode, r.stderr)
    self.assertEqual(1, len(self.log()))
    self.assertTrue(self.log()[0].endswith('B.java'))
    self.assertIn('sub', self.log()[0])

  def test_paths_from_subdirectory(self):
    self.write('sub/B.java', 'a\n')
    self.git('add', 'sub/B.java')
    self.git('commit', '-q', '-m', 'sub')
    self.write('sub/B.java', 'X\n')
    self.write('A.java', 'X\nb\nc\nd\n')
    sub = os.path.join(self.repo, 'sub')
    for path in ('.', '../sub', 'B.java'):
      open(self.fake + '.log', 'w').close()
      r = self.run_script('--', path, cwd=sub)
      self.assertEqual(0, r.returncode, r.stderr)
      self.assertEqual(1, len(self.log()), path)
      self.assertTrue(self.log()[0].endswith(os.path.join('sub', 'B.java')))

  def test_diff_relative_config(self):
    self.git('config', 'diff.relative', 'true')
    self.write('sub/B.java', 'a\n')
    self.git('add', 'sub/B.java')
    self.git('commit', '-q', '-m', 'sub')
    self.write('sub/B.java', 'X\n')
    r = self.run_script(cwd=os.path.join(self.repo, 'sub'))
    self.assertEqual(0, r.returncode, r.stderr)
    self.assertEqual(1, len(self.log()))
    self.assertTrue(self.log()[0].endswith(os.path.join('sub', 'B.java')))

  def test_diff_prefix_config(self):
    self.git('config', 'diff.noprefix', 'true')
    self.write('A.java', 'a\nb\nX\nd\n')
    self.assertEqual(0, self.run_script().returncode)
    self.assertEqual(1, len(self.log()))
    open(self.fake + '.log', 'w').close()
    self.git('config', 'diff.noprefix', 'false')
    self.git('config', 'diff.mnemonicPrefix', 'true')
    self.assertEqual(0, self.run_script().returncode)
    self.assertEqual(1, len(self.log()))

  def test_flags_and_diff(self):
    self.write('A.java', 'a\nx\nc\nd\n')
    r = self.run_script('--diff', '-a', '--skip-sorting-imports',
                        '--skip-removing-unused-imports',
                        '--skip-javadoc-formatting',
                        '--skip-reflowing-long-strings')
    self.assertEqual(0, r.returncode, r.stderr)
    cmd = self.log()[0].split()
    self.assertNotIn('-i', cmd)
    for f in ('--aosp', '--skip-sorting-imports',
              '--skip-removing-unused-imports', '--skip-javadoc-formatting',
              '--skip-reflowing-long-strings'):
      self.assertIn(f, cmd)
    self.assertIn('(before formatting)', r.stdout)
    self.assertIn('(after formatting)', r.stdout)
    self.assertIn('+X', r.stdout)
    with open(os.path.join(self.repo, 'A.java')) as f:
      self.assertEqual('a\nx\nc\nd\n', f.read())

  def test_untouched_not_formatted(self):
    r = self.run_script()
    self.assertEqual(0, r.returncode)
    self.assertEqual([], self.log())

  def test_bad_commit(self):
    r = self.run_script('nonexistent')
    self.assertEqual(1, r.returncode)
    self.assertIn('not a valid commit', r.stderr)

  def test_formatter_failure(self):
    self.write('A.java', 'X\n')
    bad = os.path.join(self.dir, 'bad')
    with open(bad, 'w') as f:
      f.write('#!/bin/sh\nexit 3\n')
    os.chmod(bad, 0o755)
    r = subprocess.run([sys.executable, SCRIPT, '-b', bad], cwd=self.repo,
                       stdout=subprocess.PIPE, stderr=subprocess.PIPE)
    self.assertEqual(3, r.returncode)

  def test_not_a_repo(self):
    r = self.run_script(cwd=self.dir)
    self.assertNotEqual(0, r.returncode)


if __name__ == '__main__':
  unittest.main()
