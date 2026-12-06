"""Tests for git-google-java-format, using a stub formatter binary."""

import json
import os
import shutil
import subprocess
import sys
import tempfile
import unittest

HERE = os.path.dirname(os.path.abspath(__file__))
TOOL = os.path.join(HERE, 'git-google-java-format')

STUB = """#!%s
import json, os, sys
with open(os.environ['GJF_STUB_LOG'], 'a') as log:
  log.write(json.dumps(sys.argv[1:]) + '\\n')
if os.environ.get('GJF_STUB_FAIL'):
  sys.exit(3)
name = sys.argv[-1]
with open(name) as f:
  text = f.read().replace('\\t', '  ')
if '-i' in sys.argv:
  with open(name, 'w') as f:
    f.write(text)
else:
  sys.stdout.write(text)
""" % sys.executable


@unittest.skipUnless(shutil.which('git'), 'git not available')
class GitGoogleJavaFormatTest(unittest.TestCase):

  def setUp(self):
    self.dir = tempfile.mkdtemp()
    self.addCleanup(shutil.rmtree, self.dir, True)
    self.repo = os.path.join(self.dir, 'repo')
    os.mkdir(self.repo)
    self.stub = os.path.join(self.dir, 'stub')
    with open(self.stub, 'w') as f:
      f.write(STUB)
    os.chmod(self.stub, 0o755)
    self.log = os.path.join(self.dir, 'log')
    self.git('init', '-q')
    self.git('config', 'user.name', 't')
    self.git('config', 'user.email', 't@example.com')
    self.git('config', 'commit.gpgsign', 'false')

  def git(self, *args, cwd=None):
    subprocess.run(['git'] + list(args), cwd=cwd or self.repo, check=True)

  def write(self, name, text):
    path = os.path.join(self.repo, name)
    os.makedirs(os.path.dirname(path), exist_ok=True)
    with open(path, 'w') as f:
      f.write(text)

  def read(self, name):
    with open(os.path.join(self.repo, name)) as f:
      return f.read()

  def commit(self, msg='c'):
    self.git('add', '-A')
    self.git('commit', '-q', '-m', msg)

  def run_tool(self, *args, cwd=None, env=None, stub=True):
    e = dict(os.environ, GJF_STUB_LOG=self.log)
    e.update(env or {})
    cmd = [sys.executable, TOOL] + (['-b', self.stub] if stub else [])
    p = subprocess.run(cmd + list(args), cwd=cwd or self.repo, env=e,
                       stdout=subprocess.PIPE, stderr=subprocess.PIPE,
                       text=True)
    return p

  def calls(self):
    if not os.path.exists(self.log):
      return []
    with open(self.log) as f:
      return [json.loads(l) for l in f]

  def five(self, name='Foo.java'):
    self.write(name, ''.join('line%d\n' % i for i in range(1, 6)))
    self.commit()

  def test_unstaged_change_reports_diff(self):
    self.five()
    self.write('Foo.java', 'line1\nline2\n\tline3\nline4\nline5\n')
    p = self.run_tool()
    self.assertEqual(p.returncode, 0, p.stderr)
    calls = self.calls()
    self.assertEqual(len(calls), 1)
    self.assertIn('3:3', calls[0])
    self.assertEqual(calls[0][-1], 'Foo.java')
    self.assertIn('(before formatting)', p.stdout)
    self.assertIn('(after formatting)', p.stdout)
    self.assertEqual(self.read('Foo.java'), 'line1\nline2\n\tline3\nline4\nline5\n')

  def test_in_place(self):
    self.five()
    self.write('Foo.java', 'line1\nline2\n\tline3\nline4\nline5\n')
    p = self.run_tool('-i')
    self.assertEqual(p.returncode, 0, p.stderr)
    self.assertIn('-i', self.calls()[0])
    self.assertEqual(self.read('Foo.java'), 'line1\nline2\n  line3\nline4\nline5\n')

  def test_commit_argument(self):
    self.five()
    self.write('Foo.java', 'line1\n\tline2\nline3\nline4\nline5\n')
    self.commit()
    self.write('Foo.java', 'line1\n\tline2\nline3\n\tline4\nline5\n')
    self.run_tool('HEAD~1')
    args = self.calls()[0]
    self.assertIn('2:2', args)
    self.assertIn('4:4', args)
    os.remove(self.log)
    self.run_tool()
    args = self.calls()[0]
    self.assertIn('4:4', args)
    self.assertNotIn('2:2', args)

  def test_paths_restrict(self):
    self.five('A.java')
    self.five('B.java')
    self.write('A.java', 'line1\n\tline2\nline3\nline4\nline5\n')
    self.write('B.java', 'line1\n\tline2\nline3\nline4\nline5\n')
    self.run_tool('--', 'A.java')
    calls = self.calls()
    self.assertEqual([c[-1] for c in calls], ['A.java'])

  def test_non_java_ignored(self):
    self.write('README.txt', 'a\n')
    self.commit()
    self.write('README.txt', 'b\n')
    p = self.run_tool()
    self.assertEqual(p.returncode, 0)
    self.assertEqual(self.calls(), [])

  def test_new_staged_file(self):
    self.five()
    self.write('New.java', 'a\nb\nc\n')
    self.git('add', 'New.java')
    self.run_tool()
    self.assertIn('1:3', self.calls()[0])

  def test_deleted_file_and_pure_deletion(self):
    self.five('Old.java')
    self.five('Keep.java')
    os.remove(os.path.join(self.repo, 'Old.java'))
    self.write('Keep.java', 'line1\nline2\nline4\nline5\n')
    p = self.run_tool()
    self.assertEqual(p.returncode, 0, p.stderr)
    self.assertEqual(self.calls(), [])

  def test_rename_with_edit(self):
    self.five('A.java')
    self.git('mv', 'A.java', 'B.java')
    self.write('B.java', 'line1\n\tline2\nline3\nline4\nline5\n')
    self.run_tool()
    args = self.calls()[0]
    self.assertEqual(args[-1], 'B.java')
    self.assertIn('2:2', args)

  def test_from_subdirectory(self):
    self.five('sub/dir/C.java')
    self.write('sub/dir/C.java', 'line1\n\tline2\nline3\nline4\nline5\n')
    sub = os.path.join(self.repo, 'sub', 'dir')
    self.run_tool(cwd=sub)
    self.assertEqual(self.calls()[0][-1], 'sub/dir/C.java')
    os.remove(self.log)
    self.run_tool('--', 'C.java', cwd=sub)
    self.assertEqual(self.calls()[0][-1], 'sub/dir/C.java')

  def test_relative_diff_script_from_subdirectory(self):
    self.five('sub/dir/C.java')
    self.write('sub/dir/C.java', 'line1\n\tline2\nline3\nline4\nline5\n')
    sub = os.path.join(self.repo, 'sub', 'dir')
    rel = os.path.relpath(os.path.join(HERE, 'google-java-format-diff.py'), sub)
    p = self.run_tool('--diff-script', rel, cwd=sub)
    self.assertEqual(p.returncode, 0, p.stderr)
    self.assertEqual(self.calls()[0][-1], 'sub/dir/C.java')

  def test_bare_jar_name_from_subdirectory(self):
    self.five('sub/dir/C.java')
    self.write('sub/dir/C.java', 'line1\n\tline2\nline3\nline4\nline5\n')
    sub = os.path.join(self.repo, 'sub', 'dir')
    bindir = os.path.join(self.dir, 'bin')
    os.mkdir(bindir)
    fake_java = os.path.join(bindir, 'java')
    with open(fake_java, 'w') as f:
      f.write(STUB)
    os.chmod(fake_java, 0o755)
    p = self.run_tool('--google-java-format-jar', 'gjf.jar', cwd=sub,
                      stub=False,
                      env={'PATH': bindir + os.pathsep + os.environ['PATH']})
    args = self.calls()[0]
    self.assertEqual(args[0], '-jar')
    self.assertEqual(args[1], os.path.join(os.path.realpath(sub), 'gjf.jar'))

  def test_hostile_git_config(self):
    self.five()
    self.git('config', 'diff.noprefix', 'true')
    self.git('config', 'color.diff', 'always')
    self.git('config', 'color.ui', 'always')
    self.write('Foo.java', 'line1\nline2\n\tline3\nline4\nline5\n')
    p = self.run_tool()
    self.assertEqual(p.returncode, 0, p.stderr)
    self.assertIn('3:3', self.calls()[0])
    self.assertEqual(self.calls()[0][-1], 'Foo.java')

  def test_options_forwarded(self):
    self.five()
    self.write('Foo.java', 'line1\n\tline2\nline3\nline4\nline5\n')
    opts = ['--aosp', '--skip-sorting-imports',
            '--skip-removing-unused-imports', '--skip-javadoc-formatting',
            '--skip-reflowing-long-strings']
    self.run_tool(*opts)
    for o in opts:
      self.assertIn(o, self.calls()[0])

  def test_no_changes(self):
    self.five()
    p = self.run_tool()
    self.assertEqual(p.returncode, 0)
    self.assertEqual(p.stdout, '')
    self.assertEqual(self.calls(), [])

  def test_outside_repo(self):
    empty = os.path.join(self.dir, 'empty')
    os.mkdir(empty)
    p = self.run_tool(cwd=empty, env={'GIT_CEILING_DIRECTORIES': self.dir})
    self.assertNotEqual(p.returncode, 0)
    self.assertTrue(p.stderr.startswith('git-google-java-format:'), p.stderr)

  def test_invalid_commit(self):
    self.five()
    p = self.run_tool('no-such-ref')
    self.assertNotEqual(p.returncode, 0)
    self.assertIn("'no-such-ref' is not a valid commit", p.stderr)

  def test_formatter_failure_propagates(self):
    self.five()
    self.write('Foo.java', 'line1\n\tline2\nline3\nline4\nline5\n')
    p = self.run_tool(env={'GJF_STUB_FAIL': '1'})
    self.assertNotEqual(p.returncode, 0)


if __name__ == '__main__':
  unittest.main()
