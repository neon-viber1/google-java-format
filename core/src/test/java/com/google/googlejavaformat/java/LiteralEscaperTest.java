/*
 * Copyright 2026 Google Inc.
 *
 * Licensed under the Apache License, Version 2.0 (the "License"); you may not use this file except
 * in compliance with the License. You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software distributed under the License
 * is distributed on an "AS IS" BASIS, WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express
 * or implied. See the License for the specific language governing permissions and limitations under
 * the License.
 */

package com.google.googlejavaformat.java;

import static com.google.common.truth.Truth.assertThat;

import com.google.common.collect.ImmutableList;
import com.google.common.collect.Range;
import com.sun.source.tree.CompilationUnitTree;
import com.sun.source.tree.LiteralTree;
import com.sun.source.util.JavacTask;
import com.sun.source.util.TreeScanner;
import java.net.URI;
import java.util.ArrayList;
import java.util.List;
import javax.tools.JavaFileObject;
import javax.tools.SimpleJavaFileObject;
import javax.tools.ToolProvider;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.junit.runners.JUnit4;

/// Tests for escaping in string and character literals.
@RunWith(JUnit4.class)
public class LiteralEscaperTest {

  private static final String TAB = "\t";

  private static String wrap(String expr) {
    return "class T {\n  Object o = " + expr + ";\n}\n";
  }

  private static List<Object> literalValues(String source) throws Exception {
    JavaFileObject file =
        new SimpleJavaFileObject(URI.create("string:///T.java"), JavaFileObject.Kind.SOURCE) {
          @Override
          public CharSequence getCharContent(boolean ignoreEncodingErrors) {
            return source;
          }
        };
    JavacTask task =
        (JavacTask)
            ToolProvider.getSystemJavaCompiler()
                .getTask(null, null, null, ImmutableList.of(), null, ImmutableList.of(file));
    List<Object> values = new ArrayList<>();
    for (CompilationUnitTree unit : task.parse()) {
      new TreeScanner<Void, Void>() {
        @Override
        public Void visitLiteral(LiteralTree tree, Void unused) {
          values.add(tree.getValue());
          return null;
        }
      }.scan(unit, null);
    }
    return values;
  }

  private static void assertFormats(String input, String expected) throws Exception {
    String output = new Formatter().formatSource(input);
    assertThat(output).isEqualTo(expected);
    assertThat(literalValues(output)).containsExactlyElementsIn(literalValues(input)).inOrder();
    // idempotent
    assertThat(new Formatter().formatSource(output)).isEqualTo(output);
  }

  private static void assertEscapes(String literal, String expected) throws Exception {
    assertFormats(wrap(literal), wrap(expected));
  }

  private static void assertUnchanged(String literal) throws Exception {
    assertEscapes(literal, literal);
  }

  @Test
  public void rawTab() throws Exception {
    assertEscapes("\"a" + TAB + "b\"", "\"a\\tb\"");
    assertEscapes("'" + TAB + "'", "'\\t'");
  }

  @Test
  public void octalEscapes() throws Exception {
    assertEscapes("\"\\011\"", "\"\\t\"");
    assertEscapes("\"\\12\"", "\"\\n\"");
    assertEscapes("\"\\015\"", "\"\\r\"");
    assertEscapes("\"\\10\"", "\"\\b\"");
    assertEscapes("\"\\014\"", "\"\\f\"");
    assertEscapes("\"\\42\"", "\"\\\"\"");
    assertEscapes("\"\\047\"", "\"\\'\"");
    assertEscapes("\"\\134\"", "\"\\\\\"");
    assertEscapes("'\\11'", "'\\t'");
  }

  @Test
  public void unicodeEscapes() throws Exception {
    assertEscapes("\"\\u0009\"", "\"\\t\"");
    assertEscapes("\"\\uuu0009\"", "\"\\t\"");
    assertEscapes("'\\u0008'", "'\\b'");
    assertEscapes("\"\\u000c\"", "\"\\f\"");
    assertEscapes("\"\\u0027\"", "\"\\'\"");
    assertEscapes("'\\u0022'", "'\\\"'");
    assertEscapes("\"\\u005c\\u005c\"", "\"\\\\\"");
    assertEscapes("\"\\u005cn\"", "\"\\n\"");
  }

  @Test
  public void rawWhitespaceWithoutSpecialEscape() throws Exception {
    assertEscapes("\"a\u000bb\"", "\"a\\u000bb\"");
    assertEscapes("\"a\u00a0b\"", "\"a\\u00a0b\"");
    assertEscapes("\"a\u2003b\"", "\"a\\u2003b\"");
    assertEscapes("\"a\u3000b\"", "\"a\\u3000b\"");
    assertEscapes("'\u2028'", "'\\u2028'");
  }

  @Test
  public void unchanged() throws Exception {
    assertUnchanged("\"\\u00a0\"");
    assertUnchanged("\"\\013\"");
    assertUnchanged("\"\\\\u0009\"");
    assertUnchanged("\"\\\\011\"");
    assertUnchanged("\"it's\"");
    assertUnchanged("'\"'");
    assertUnchanged("\"a b\"");
    assertUnchanged("\"\\040\"");
    assertUnchanged("\"\\u0020\"");
    assertUnchanged("\"\\t\\n\"");
    assertUnchanged("\"\\\\\"");
    assertUnchanged("\"\\0\"");
  }

  @Test
  public void textBlockUnchanged() throws Exception {
    String input = "class T {\n  String s =\n      \"\"\"\n" + TAB + "a" + TAB + "b\n" + TAB + "\"\"\";\n}\n";
    assertThat(new Formatter().formatSource(input)).contains(TAB + "b");
    assertThat(new Formatter().formatSource(input)).doesNotContain("\\t");
  }

  @Test
  public void contexts() throws Exception {
    String lit = "\"a" + TAB + "b\"";
    assertFormats(
        "class T {\n  int n = " + lit + ".length();\n}\n", "class T {\n  int n = \"a\\tb\".length();\n}\n");
    assertFormats(
        "class T {\n  void f() {\n    g(" + lit + ");\n  }\n}\n",
        "class T {\n  void f() {\n    g(\"a\\tb\");\n  }\n}\n");
    assertFormats(
        "class T {\n  String s = \"x\" + " + lit + " + y;\n}\n",
        "class T {\n  String s = \"x\" + \"a\\tb\" + y;\n}\n");
    assertFormats(
        "@SuppressWarnings(" + lit + ")\nclass T {}\n",
        "@SuppressWarnings(\"a\\tb\")\nclass T {}\n");
    assertFormats(
        "class T {\n  int f(String s) {\n    return switch (s) {\n      case " + lit
            + " -> 1;\n      default -> 2;\n    };\n  }\n}\n",
        "class T {\n  int f(String s) {\n    return switch (s) {\n      case \"a\\tb\" -> 1;\n"
            + "      default -> 2;\n    };\n  }\n}\n");
  }

  @Test
  public void cleanupDisabled() throws Exception {
    String input = wrap("\"a" + TAB + "b\"");
    Formatter formatter = new Formatter(JavaFormatterOptions.builder().cleanup(false).build());
    assertThat(formatter.formatSource(input)).isEqualTo(input);
  }

  @Test
  public void lineRanges() throws Exception {
    String input =
        "class T {\n  String a = \"a" + TAB + "b\";\n  String b = \"c" + TAB + "d\";\n}\n";
    String output =
        new Formatter().formatSource(input, ImmutableList.of(Range.closedOpen(input.indexOf(TAB), input.indexOf(TAB) + 1)));
    assertThat(output)
        .isEqualTo(
            "class T {\n  String a = \"a\\tb\";\n  String b = \"c" + TAB + "d\";\n}\n");
  }

  @Test
  public void reflowKeepsEscapesIntact() throws Exception {
    String body = ("word" + TAB).repeat(30);
    String input = wrap("\"" + body + "\"");
    String output = new Formatter().formatSource(input);
    assertThat(output).doesNotContain(TAB + "w");
    assertThat(output).contains("\\t");
    assertThat(output).doesNotContain("\\\n");
    assertThat(String.join("", literalValues(output).stream().map(Object::toString).toList()))
        .isEqualTo(String.join("", literalValues(input).stream().map(Object::toString).toList()));
    assertThat(new Formatter().formatSource(output)).isEqualTo(output);
  }
}
