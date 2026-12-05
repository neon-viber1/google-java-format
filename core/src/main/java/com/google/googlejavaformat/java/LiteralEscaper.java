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

import com.google.common.collect.ImmutableList;
import com.google.common.collect.Range;
import com.google.googlejavaformat.java.JavaInput.Tok;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;

/// Escapes whitespace characters other than ASCII space in string and character literals, and
/// replaces octal and Unicode escapes with the special escape sequence for the same character
/// (Google Java Style 2.3.1 and 2.3.2).
///
/// Text blocks are left alone. Unicode escapes are translated before lexing, so only those that
/// stand for `\b`, `\t` and `\f` are rewritten; the others would change token boundaries. Octal
/// `\040` is not rewritten to `\s`, which is not available before Java 15.
final class LiteralEscaper {

  static ImmutableList<Replacement> findReplacements(
      String contents, ImmutableList<Tok> toks, Collection<Range<Integer>> ranges) {
    List<Replacement> replacements = new ArrayList<>();
    for (Tok tok : toks) {
      if (!tok.isToken()) {
        continue;
      }
      String text = tok.getOriginalText();
      if (text.length() < 2 || text.startsWith("\"\"\"")) {
        continue;
      }
      char quote = text.charAt(0);
      if (quote != '"' && quote != '\'') {
        continue;
      }
      int start = tok.getPosition();
      Range<Integer> tokRange = Range.closedOpen(start, start + text.length());
      if (ranges.stream().noneMatch(r -> r.isConnected(tokRange) && !r.intersection(tokRange).isEmpty())) {
        continue;
      }
      String rewritten = rewrite(text);
      if (!rewritten.equals(text)) {
        replacements.add(Replacement.create(start, start + text.length(), rewritten));
      }
    }
    return ImmutableList.copyOf(replacements);
  }

  static String rewrite(String text) {
    StringBuilder sb = new StringBuilder(text.length());
    int i = 0;
    int n = text.length();
    while (i < n) {
      char c = text.charAt(i);
      if (c != '\\') {
        sb.append(escapeWhitespace(c));
        i++;
        continue;
      }
      // A backslash preceded by an even number of backslashes may start a Unicode escape.
      int j = i + 1;
      if (j < n && text.charAt(j) == 'u') {
        while (j < n && text.charAt(j) == 'u') {
          j++;
        }
        if (j + 4 <= n && isHex(text, j, j + 4)) {
          int value = Integer.parseInt(text.substring(j, j + 4), 16);
          String special = value == 8 ? "\\b" : value == 9 ? "\\t" : value == 12 ? "\\f" : null;
          if (value == '\\') {
            // \u005c is translated to a backslash, which starts an escape sequence with whatever
            // follows. Don't try to interpret the rest of the literal.
            sb.append(text, i, n);
            break;
          }
          sb.append(special != null ? special : text.substring(i, j + 4));
          i = j + 4;
          continue;
        }
      }
      if (j < n && text.charAt(j) >= '0' && text.charAt(j) <= '7') {
        int end = j + 1;
        int max = text.charAt(j) <= '3' ? 3 : 2;
        while (end < n && end - j < max && text.charAt(end) >= '0' && text.charAt(end) <= '7') {
          end++;
        }
        String special = octal(Integer.parseInt(text.substring(j, end), 8));
        if (end - j < max && startsUnicodeOctalDigit(text, end)) {
          // A Unicode escape for an octal digit extends this octal escape; leave it alone.
          special = null;
        }
        sb.append(special != null ? special : text.substring(i, end));
        i = end;
        continue;
      }
      // Any other escape (including an escaped backslash): copy both characters.
      sb.append(c);
      if (j < n) {
        sb.append(text.charAt(j));
      }
      i = j + 1;
    }
    return sb.toString();
  }

  /// Returns true if a Unicode escape for an octal digit (0-7) starts at `pos`.
  private static boolean startsUnicodeOctalDigit(String s, int pos) {
    int n = s.length();
    if (pos >= n || s.charAt(pos) != '\\') {
      return false;
    }
    int j = pos + 1;
    if (j >= n || s.charAt(j) != 'u') {
      return false;
    }
    while (j < n && s.charAt(j) == 'u') {
      j++;
    }
    if (j + 4 > n || !isHex(s, j, j + 4)) {
      return false;
    }
    int value = Integer.parseInt(s.substring(j, j + 4), 16);
    return value >= '0' && value <= '7';
  }

  private static boolean isHex(String s, int from, int to) {
    for (int k = from; k < to; k++) {
      if (Character.digit(s.charAt(k), 16) < 0) {
        return false;
      }
    }
    return true;
  }

  private static String octal(int value) {
    return switch (value) {
      case 010 -> "\\b";
      case 011 -> "\\t";
      case 012 -> "\\n";
      case 014 -> "\\f";
      case 015 -> "\\r";
      case 042 -> "\\\"";
      case 047 -> "\\'";
      case 0134 -> "\\\\";
      default -> null;
    };
  }

  private static String escapeWhitespace(char c) {
    if (c == ' ') {
      return " ";
    }
    if (c == '\t') {
      return "\\t";
    }
    if (c == '\f') {
      return "\\f";
    }
    if (Character.isWhitespace(c) || Character.getType(c) == Character.SPACE_SEPARATOR) {
      return String.format("\\u%04x", (int) c);
    }
    return String.valueOf(c);
  }

  private LiteralEscaper() {}
}
