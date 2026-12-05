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
import com.sun.source.tree.LiteralTree;
import com.sun.source.util.TreeScanner;
import com.sun.tools.javac.util.Context;
import java.util.ArrayList;
import java.util.List;
import javax.tools.Diagnostic;
import javax.tools.JavaFileObject;
import org.jspecify.annotations.Nullable;
import org.junit.Test;

/// Tests for [LiteralEscaper].
public class LiteralEscaperTest {

  private static List<Object> literalValues(String source) {
    List<Diagnostic<? extends JavaFileObject>> diagnostics = new ArrayList<>();
    var unit = Trees.parse(new Context(), diagnostics, /* allowStringFolding= */ false, source);
    assertThat(diagnostics).isEmpty();
    List<Object> values = new ArrayList<>();
    new TreeScanner<@Nullable Void, @Nullable Void>() {
      @Override
      public @Nullable Void visitLiteral(LiteralTree node, @Nullable Void unused) {
        values.add(node.getValue());
        return null;
      }
    }.scan(unit, null);
    return values;
  }

  /// Formats `literal` as the initializer of a `String` or `char` field and returns the formatted
  /// initializer text.
  private static String format(String literal) throws Exception {
    String type = literal.startsWith("'") ? "char" : "String";
    String input = "class T {\n  " + type + " x = " + literal + ";\n}\n";
    String output = new Formatter().formatSource(input);
    assertThat(literalValues(output)).isEqualTo(literalValues(input));
    assertThat(new Formatter().formatSource(output)).isEqualTo(output);
    String prefix = "  " + type + " x = ";
    int start = output.indexOf(prefix) + prefix.length();
    return output.substring(start, output.indexOf(";\n", start));
  }

  @Test
  public void tabInString() throws Exception {
    assertThat(format("\"x\ty\"")).isEqualTo("\"x\\ty\"");
  }

  @Test
  public void tabInChar() throws Exception {
    assertThat(format("'\t'")).isEqualTo("'\\t'");
  }

  @Test
  public void otherWhitespace() throws Exception {
    assertThat(format("\"\f\"")).isEqualTo("\"\\f\"");
    assertThat(format("\"\u000b\"")).isEqualTo("\"\\u000b\"");
    assertThat(format("\"\u2003\"")).isEqualTo("\"\\u2003\"");
    assertThat(format("\"\u00a0\"")).isEqualTo("\"\\u00a0\"");
    assertThat(format("\" a b \"")).isEqualTo("\" a b \"");
  }

  @Test
  public void octalEscapes() throws Exception {
    assertThat(format("\"\\010\\10\"")).isEqualTo("\"\\b\\b\"");
    assertThat(format("\"\\011\\11\"")).isEqualTo("\"\\t\\t\"");
    assertThat(format("\"\\012\"")).isEqualTo("\"\\n\"");
    assertThat(format("\"\\014\"")).isEqualTo("\"\\f\"");
    assertThat(format("\"\\015\"")).isEqualTo("\"\\r\"");
    assertThat(format("\"\\042\"")).isEqualTo("\"\\\"\"");
    assertThat(format("'\\047'")).isEqualTo("'\\''");
    assertThat(format("\"\\134\"")).isEqualTo("\"\\\\\"");
    assertThat(format("\"\\0111\"")).isEqualTo("\"\\t1\"");
  }

  @Test
  public void octalEscapesLeftAlone() throws Exception {
    assertThat(format("\"\\040\"")).isEqualTo("\"\\040\"");
    assertThat(format("\"\\0\"")).isEqualTo("\"\\0\"");
    assertThat(format("\"\\177\"")).isEqualTo("\"\\177\"");
  }

  @Test
  public void unicodeEscapes() throws Exception {
    assertThat(format("\"\\u0009\"")).isEqualTo("\"\\t\"");
    assertThat(format("\"\\uu0009\"")).isEqualTo("\"\\t\"");
    assertThat(format("\"\\u0008\"")).isEqualTo("\"\\b\"");
    assertThat(format("\"\\u000C\"")).isEqualTo("\"\\f\"");
  }

  @Test
  public void unicodeEscapesLeftAlone() throws Exception {
    for (String escape :
        ImmutableList.of("\\u0027", "\\u005c\\u005c", "\\u0041", "\\u000b", "\\u2003")) {
      assertThat(format("\"" + escape + "\"")).isEqualTo("\"" + escape + "\"");
    }
  }

  @Test
  public void unicodeBackslashEscapeFollowedByEscape() throws Exception {
    for (String literal :
        ImmutableList.of("\"\\u005c\\011\"", "\"\\u005c\\010\"", "\"\\u005c\\\\u0009\"")) {
      assertThat(format(literal)).isEqualTo(literal);
    }
  }

  @Test
  public void octalEscapeFollowedByUnicodeDigit() throws Exception {
    for (String literal :
        ImmutableList.of("\"\\11\\u0031\"", "\"\\0\\u0031\"")) {
      assertThat(format(literal)).isEqualTo(literal);
    }
    // A full three-digit octal escape cannot be extended.
    assertThat(format("\"\\011\\u0039\"")).isEqualTo("\"\\t\\u0039\"");
    assertThat(format("\"\\011\\u0031\"")).isEqualTo("\"\\t\\u0031\"");
  }

  @Test
  public void escapedBackslashesRespected() throws Exception {
    assertThat(format("\"\\\\011\"")).isEqualTo("\"\\\\011\"");
    assertThat(format("\"\\\\u0009\"")).isEqualTo("\"\\\\u0009\"");
  }

  @Test
  public void textBlocksUnchanged() throws Exception {
    String input = "class T {\n  String x =\n      \"\"\"\n      a\tb\\011\n      \"\"\";\n}\n";
    assertThat(new Formatter().formatSource(input)).isEqualTo(input);
  }

  @Test
  public void cleanupDisabled() throws Exception {
    String input = "class T {\n  String x = \"a\tb\\011\\u0009\";\n}\n";
    Formatter formatter = new Formatter(JavaFormatterOptions.builder().cleanup(false).build());
    assertThat(formatter.formatSource(input)).isEqualTo(input);
  }

  @Test
  public void onlyRequestedRange() throws Exception {
    String input = "class T {\n  String a = \"x\ty\";\n  String b = \"x\ty\";\n}\n";
    int start = input.indexOf("String b");
    int end = input.indexOf('\n', start);
    String output =
        new Formatter()
            .formatSource(input, ImmutableList.of(Range.closedOpen(start, end)));
    assertThat(output)
        .isEqualTo("class T {\n  String a = \"x\ty\";\n  String b = \"x\\ty\";\n}\n");
  }

  @Test
  public void longStringReflowStillFits() throws Exception {
    String input =
        "class T {\n  String x = \"" + "a\tb ".repeat(30) + "\";\n}\n";
    String output = new Formatter().formatSourceAndFixImports(input);
    for (String line : output.split("\n")) {
      assertThat(line.length()).isAtMost(100);
    }
    assertThat(output).doesNotContain("\t");
    assertThat(new Formatter().formatSourceAndFixImports(output)).isEqualTo(output);
  }
}
