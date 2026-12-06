"""Tests for git-google-java-format, using a fake formatter binary."""

import json
import os
import subprocess
import sys
import tempfile
import unittest

HERE = os.path.dirname(os.path.abspath(__file__))
SCRIPT = os.path.join(HERE, 'git-google-java-format')

FAKE = '''#!{python}
import json, os, sys
argv = sys.argv[1:]
with open(os.environ['FAKE_GJF_LOG'], 'a') as log:
  log.write(json.dumps(argv) + '\\n')
if os.environ.get('FAKE_GJF_EXIT'):
  sys.exit(int(os.environ['FAKE_GJF_EXIT']))
name = argv[-1]
ranges = [tuple(map(int, argv[i + 1].split(':')))
          for i, a in enumerate(argv) if a == '-lines']
out = []
for n, line in enumerate(open(name).read().split('\\n'), 1):
  if any(a <= n <= b for a, b in ranges) and line:
    line = 'FORMATTED ' + line
  out.append(line)
text = '\\n'.join(out)
if '-i' in argv:
  open(name, 'w').write(text)
else:
  sys.stdout.write(text)
'''


class GitGoogleJavaFormatTest(unittest.TestCase):

  def setUp(self):
    self.tmp = tempfile.TemporaryDirectory()
    self.addCleanup(self.tmp.cleanup)
    root = os.path.realpath(self.tmp.name)
    self.repo = os.path.join(root, 'repo')
    os.makedirs(os.path.join(self.repo, 'src'))
    self.log = os.path.join(root, 'log')
    self.fake = os.path.join(root, 'fake-gjf')
    with open(self.fake, 'w') as f:
      f.write(FAKE.format(python=sys.executable))
    os.chmod(self.fake, 0o755)
    self.env = dict(os.environ, FAKE_GJF_LOG=self.log)
    self.env.pop('FAKE_GJF_EXIT', None)
    self.git('init', '-q')
    self.write('src/Foo.java', self.numbered())
    self.write('src/Bar.java', self.numbered())
    self.write('README.txt', 'hello\n')
    self.git('add', '.')
    self.commit('initial')

  @staticmethod
  def numbered():
    return ''.join('line%d\n' % i for i in range(1, 11))

  def git(self, *args, cwd=None):
    return subprocess.run(
        ['git', '-c', 'user.name=T', '-c', 'user.email=t@example.com',
         '-c', 'commit.gpgsign=false'] + list(args),
        cwd=cwd or self.repo, check=True, env=self.env,
        stdout=subprocess.PIPE, stderr=subprocess.PIPE)

  def commit(self, msg):
    self.git('commit', '-q', '-m', msg)

  def write(self, name, text):
    with open(os.path.join(self.repo, name), 'w') as f:
      f.write(text)

  def read(self, name):
    with open(os.path.join(self.repo, name)) as f:
      return f.read()

  def edit(self, name, linenos):
    lines = self.read(name).split('\n')
    for n in linenos:
      lines[n - 1] += ' edited'
    self.write(name, '\n'.join(lines))

  def run_tool(self, *args, cwd=None, formatter=True):
    cmd = [sys.executable, SCRIPT]
    if formatter:
      cmd += ['--binary', self.fake]
    return subprocess.run(cmd + list(args), cwd=cwd or self.repo,
                          env=self.env, stdout=subprocess.PIPE,
                          stderr=subprocess.PIPE, text=True)

  def calls(self):
    if not os.path.exists(self.log):
      return []
    with open(self.log) as f:
      return [json.loads(l) for l in f if l.strip()]

  def formatted_lines(self, name):
    return [n for n, l in enumerate(self.read(name).split('\n'), 1)
            if l.startswith('FORMATTED ')]

  def test_unstaged_edit(self):
    self.edit('src/Foo.java', [3, 7])
    r = self.run_tool()
    self.assertEqual(r.returncode, 0, r.stderr)
    (call,) = self.calls()
    self.assertIn('-i', call)
    self.assertEqual(call.count('-lines'), 2)
    self.assertIn('3:3', call)
    self.assertIn('7:7', call)
    self.assertEqual(call[-1], 'src/Foo.java')
    self.assertEqual(self.formatted_lines('src/Foo.java'), [3, 7])

  def test_staged_edit(self):
    self.edit('src/Foo.java', [3, 7])
    self.git('add', 'src/Foo.java')
    r = self.run_tool()
    self.assertEqual(r.returncode, 0, r.stderr)
    self.assertEqual(self.formatted_lines('src/Foo.java'), [3, 7])

  def test_commit_argument(self):
    self.edit('src/Foo.java', [2])
    self.git('commit', '-q', '-am', 'second')
    self.edit('src/Foo.java', [8])
    r = self.run_tool('HEAD~1')
    self.assertEqual(r.returncode, 0, r.stderr)
    self.assertEqual(self.formatted_lines('src/Foo.java'), [2, 8])

  def test_paths(self):
    self.edit('src/Foo.java', [3])
    self.edit('src/Bar.java', [3])
    r = self.run_tool('--', 'src/Foo.java')
    self.assertEqual(r.returncode, 0, r.stderr)
    self.assertEqual(self.formatted_lines('src/Foo.java'), [3])
    self.assertEqual(self.formatted_lines('src/Bar.java'), [])

  def test_non_java_only(self):
    self.write('README.txt', 'changed\n')
    r = self.run_tool()
    self.assertEqual(r.returncode, 0, r.stderr)
    self.assertEqual(self.calls(), [])

  def test_deleted_file(self):
    os.remove(os.path.join(self.repo, 'src/Bar.java'))
    self.edit('src/Foo.java', [3])
    r = self.run_tool()
    self.assertEqual(r.returncode, 0, r.stderr)
    self.assertEqual([c[-1] for c in self.calls()], ['src/Foo.java'])

  def test_renamed_file(self):
    self.git('mv', 'src/Foo.java', 'src/Baz.java')
    self.edit('src/Baz.java', [4])
    r = self.run_tool()
    self.assertEqual(r.returncode, 0, r.stderr)
    self.assertEqual(self.formatted_lines('src/Baz.java'), [4])

  def test_subdirectory(self):
    self.edit('src/Foo.java', [5])
    r = self.run_tool('--', 'Foo.java', cwd=os.path.join(self.repo, 'src'))
    self.assertEqual(r.returncode, 0, r.stderr)
    self.assertEqual(self.formatted_lines('src/Foo.java'), [5])

  def test_diff_mode(self):
    self.edit('src/Foo.java', [3])
    before = self.read('src/Foo.java')
    r = self.run_tool('--diff')
    self.assertEqual(r.returncode, 0, r.stderr)
    self.assertEqual(self.read('src/Foo.java'), before)
    self.assertNotIn('-i', self.calls()[0])
    self.assertIn('(after formatting)', r.stdout)
    self.assertIn('+FORMATTED ', r.stdout)

  def test_passthrough_flags(self):
    self.edit('src/Foo.java', [3])
    r = self.run_tool('--aosp', '--skip-sorting-imports',
                      '--skip-removing-unused-imports',
                      '--skip-javadoc-formatting',
                      '--skip-reflowing-long-strings')
    self.assertEqual(r.returncode, 0, r.stderr)
    (call,) = self.calls()
    for flag in ('--aosp', '--skip-sorting-imports',
                 '--skip-removing-unused-imports',
                 '--skip-javadoc-formatting', '--skip-reflowing-long-strings'):
      self.assertIn(flag, call)

  def test_not_a_git_repo(self):
    with tempfile.TemporaryDirectory() as d:
      env = dict(self.env, GIT_CEILING_DIRECTORIES=os.path.dirname(d))
      r = subprocess.run([sys.executable, SCRIPT, '--binary', self.fake],
                         cwd=d, env=env, stdout=subprocess.PIPE,
                         stderr=subprocess.PIPE, text=True)
    self.assertEqual(r.returncode, 1)
    self.assertIn('not a git repository', r.stderr)

  def test_invalid_commit(self):
    r = self.run_tool('nosuchref')
    self.assertEqual(r.returncode, 1)
    self.assertIn('invalid commit', r.stderr)

  def test_formatter_exit_code(self):
    self.edit('src/Foo.java', [3])
    self.env['FAKE_GJF_EXIT'] = '3'
    r = self.run_tool()
    self.assertEqual(r.returncode, 3)

  def test_untracked_file(self):
    self.write('src/New.java', self.numbered())
    r = self.run_tool()
    self.assertEqual(r.returncode, 0, r.stderr)
    self.assertEqual(self.calls(), [])
    self.assertEqual(self.formatted_lines('src/New.java'), [])


if __name__ == '__main__':
  unittest.main()
