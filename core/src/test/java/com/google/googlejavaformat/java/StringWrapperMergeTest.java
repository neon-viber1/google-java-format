/*
 * Copyright 2025 Google Inc.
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

import com.google.common.collect.ImmutableRangeSet;
import com.google.common.collect.Range;
import java.io.StringWriter;
import java.lang.reflect.Field;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import javax.tools.JavaCompiler;
import javax.tools.ToolProvider;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.junit.runners.JUnit4;

/// Tests that [StringWrapper] merges adjacent string literals in a concatenation.
@RunWith(JUnit4.class)
public class StringWrapperMergeTest {

  private static String wrap(String input) throws Exception {
    return StringWrapper.wrap(100, input, new Formatter());
  }

  private static void assertMerged(String input, String expected) throws Exception {
    assertThat(wrap(input)).isEqualTo(expected);
    assertThat(wrap(expected)).isEqualTo(expected);
  }

  private static void assertUnchanged(String input) throws Exception {
    assertMerged(input, input);
  }

  @Test
  public void methodArgument() throws Exception {
    String input =
        """
        class T {
          void f() {
            throw new IllegalStateException(
                String.format(
                    "SubmitRuleEvaluator.evaluate for change %s " + "returned empty list for %s in %s",
                    cd.getId(), patchSet.getId(), cd.change().getProject().get()));
          }
        }
        """;
    String expected =
        """
        class T {
          void f() {
            throw new IllegalStateException(
                String.format(
                    "SubmitRuleEvaluator.evaluate for change %s returned empty list for %s in %s",
                    cd.getId(), patchSet.getId(), cd.change().getProject().get()));
          }
        }
        """;
    assertMerged(input, expected);
  }

  @Test
  public void wrappedInput_viaFormatter() throws Exception {
    String input =
        """
        class T {
          void f() {
            throw new IllegalStateException(String.format(
                "SubmitRuleEvaluator.evaluate for change %s " +
                "returned empty list for %s in %s",
                cd.getId(),
                patchSet.getId(),
                cd.change().getProject().get()));
          }
        }
        """;
    String expected =
        """
        class T {
          void f() {
            throw new IllegalStateException(
                String.format(
                    "SubmitRuleEvaluator.evaluate for change %s returned empty list for %s in %s",
                    cd.getId(), patchSet.getId(), cd.change().getProject().get()));
          }
        }
        """;
    assertThat(new Formatter().formatSourceAndFixImports(input)).isEqualTo(expected);
  }

  @Test
  public void initializer() throws Exception {
    assertMerged(
        "class T {\n  String s = \"a \" + \"b\";\n}\n", "class T {\n  String s = \"a b\";\n}\n");
  }

  @Test
  public void threeLiterals() throws Exception {
    assertMerged(
        "class T {\n  String s = \"a\" + \"b\" + \"c\";\n}\n",
        "class T {\n  String s = \"abc\";\n}\n");
  }

  @Test
  public void nonLiteralPrefix() throws Exception {
    assertMerged(
        "class T {\n  String s = x + \"a\" + \"b\";\n}\n",
        "class T {\n  String s = x + \"ab\";\n}\n");
  }

  @Test
  public void nonLiteralSuffix() throws Exception {
    assertMerged(
        "class T {\n  String s = \"a\" + \"b\" + x;\n}\n",
        "class T {\n  String s = \"ab\" + x;\n}\n");
  }

  @Test
  public void nonLiteralBetween() throws Exception {
    assertUnchanged("class T {\n  String s = \"a\" + x + \"b\";\n}\n");
  }

  @Test
  public void compoundAssignment() throws Exception {
    assertMerged(
        "class T {\n  void f(String s) {\n    s += \"a\" + \"b\";\n  }\n}\n",
        "class T {\n  void f(String s) {\n    s += \"ab\";\n  }\n}\n");
  }

  @Test
  public void annotationValue() throws Exception {
    assertMerged(
        "class T {\n  @SuppressWarnings(\"a\" + \"b\")\n  void f() {}\n}\n",
        "class T {\n  @SuppressWarnings(\"ab\")\n  void f() {}\n}\n");
  }

  @Test
  public void parenthesized() throws Exception {
    // A parenthesized operand is not adjacent to the literal outside the parentheses.
    assertUnchanged("class T {\n  String s = \"a\" + (\"b\" + x);\n}\n");
    assertUnchanged("class T {\n  String s = (\"a\" + x) + \"b\";\n}\n");
    // A chain wholly inside parentheses is still merged, and the parentheses are kept.
    assertMerged(
        "class T {\n  String s = (\"a\" + \"b\");\n}\n", "class T {\n  String s = (\"ab\");\n}\n");
  }

  @Test
  public void receiver() throws Exception {
    assertUnchanged("class T {\n  int s = \"a\" + \"b\".length();\n}\n");
  }

  @Test
  public void charAndNumeric() throws Exception {
    assertUnchanged("class T {\n  String s = \"a\" + 'b';\n  int i = 1 + 2;\n}\n");
  }

  @Test
  public void textBlock() throws Exception {
    assertUnchanged(
        "class T {\n"
            + "  String s = \"\"\"\n"
            + "      a\n"
            + "      \"\"\" + \"b\";\n"
            + "  String t = \"a\" + \"\"\"\n"
            + "      b\n"
            + "      \"\"\";\n"
            + "}\n");
  }

  @Test
  public void comment() throws Exception {
    assertUnchanged("class T {\n  String s = \"a\" /* c */ + \"b\";\n}\n");
  }

  @Test
  public void differentLines() throws Exception {
    String input =
        """
        class T {
          String s =
              "one long incredibly unbroken sentence moving from topic to topic so that no one had a"
                  + " chance to interrupt";
        }
        """;
    assertUnchanged(input);
  }

  @Test
  public void reflowedOutputIsStable() throws Exception {
    String input =
        """
        class T {
          String s = "one long incredibly unbroken sentence moving from topic to topic so that no one had a chance to interrupt" + "x";
        }
        """;
    String once = wrap(input);
    assertThat(wrap(once)).isEqualTo(once);
  }

  @Test
  public void octalEscapeBoundary() throws Exception {
    assertUnchanged("class T {\n  String s = \"\\1\" + \"2\";\n}\n");
    assertUnchanged("class T {\n  String s = \"a\\12\" + \"3\";\n}\n");
    assertMerged(
        "class T {\n  String s = \"\\1\" + \"a\";\n}\n", "class T {\n  String s = \"\\1a\";\n}\n");
    assertMerged(
        "class T {\n  String s = \"\\123\" + \"4\";\n}\n",
        "class T {\n  String s = \"\\1234\";\n}\n");
    assertMerged(
        "class T {\n  String s = \"\\\\1\" + \"2\";\n}\n",
        "class T {\n  String s = \"\\\\12\";\n}\n");
  }

  @Test
  public void emptyLiteralsAreNotMerged() throws Exception {
    assertUnchanged("class T {\n  String s = \"\\1\" + \"\" + \"2\";\n}\n");
  }

  @Test
  public void unicodeEscapesAreNotMerged() throws Exception {
    assertUnchanged("class T {\n  String s = \"\\u0041\" + \"n\";\n}\n");
  }

  @Test
  public void respectsCharacterRanges() throws Exception {
    String input = "class T {\n  String s = \"a\" + \"b\";\n  String t = \"c\" + \"d\";\n}\n";
    int tStart = input.indexOf("String t");
    assertThat(
            StringWrapper.wrap(
                100,
                input,
                new Formatter(),
                ImmutableRangeSet.of(Range.closedOpen(tStart, input.length()))))
        .isEqualTo("class T {\n  String s = \"a\" + \"b\";\n  String t = \"cd\";\n}\n");
  }

  @Test
  public void disabledWithoutReflowing() throws Exception {
    String input = "class T {\n  String s = \"a \" + \"b\";\n}\n";
    assertThat(new Formatter().formatSource(input)).isEqualTo(input);
  }

  /// The merged literals must evaluate to the same strings as the originals.
  @Test
  public void valuesAreUnchanged() throws Exception {
    String[] expressions = {
      "\"a \" + \"b\"",
      "\"a\" + \"b\" + \"c\"",
      "\"\\1\" + \"2\"",
      "\"a\\12\" + \"3\"",
      "\"\\1\" + \"a\"",
      "\"\\123\" + \"4\"",
      "\"\\\\1\" + \"2\"",
      "\"\\1\" + \"\" + \"2\"",
      "\"\\u0041\" + \"n\"",
      "\"\\t\" + \"x\" + 1 + 2 + \"y\" + \"z\"",
      "1 + 2 + \"a\" + \"b\"",
      "\"a\" + 'b' + \"c\" + \"d\"",
      "\"\\0\" + \"7\"",
      "\"\\377\" + \"1\"",
      "\"\\47\" + \"7\"",
    };
    StringBuilder sb = new StringBuilder("class T {\n");
    for (int i = 0; i < expressions.length; i++) {
      sb.append("  static final String S")
          .append(i)
          .append(" = ")
          .append(expressions[i])
          .append(";\n");
    }
    sb.append("}\n");
    String input = sb.toString();
    String output = wrap(input);
    assertThat(output).isNotEqualTo(input);
    for (int i = 0; i < expressions.length; i++) {
      assertThat(constant(output, i)).isEqualTo(constant(input, i));
    }
  }

  private static String constant(String source, int index) throws Exception {
    Path dir = Files.createTempDirectory("merge");
    Path file = dir.resolve("T.java");
    Files.writeString(file, source);
    JavaCompiler compiler = ToolProvider.getSystemJavaCompiler();
    StringWriter diagnostics = new StringWriter();
    int result =
        compiler
                .getTask(
                    diagnostics,
                    null,
                    null,
                    List.of("-d", dir.toString()),
                    null,
                    compiler.getStandardFileManager(null, null, null).getJavaFileObjects(file))
                .call()
            ? 0
            : 1;
    assertThat(result).isEqualTo(0);
    try (URLClassLoader loader = new URLClassLoader(new URL[] {dir.toUri().toURL()})) {
      Field field = loader.loadClass("T").getDeclaredField("S" + index);
      field.setAccessible(true);
      return (String) field.get(null);
    }
  }
}
