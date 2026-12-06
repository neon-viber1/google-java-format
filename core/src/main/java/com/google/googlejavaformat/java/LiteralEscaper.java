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
import com.sun.tools.javac.parser.Tokens.TokenKind;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;

/// Rewrites string and character literals to follow the escaping rules of Google Java Style
/// sections 2.3.1 and 2.3.2:
///
/// * whitespace characters other than the ASCII space are escaped, using the special escape
///   sequence if there is one and a Unicode escape otherwise;
/// * characters that have a special escape sequence (`\b \t \n \f \r \" \' \\`) are written with
///   it rather than with an octal or Unicode escape.
///
/// The value of every literal is preserved. Text blocks are not changed.
final class LiteralEscaper {

  /// One logical character of a literal, after Unicode escapes are translated.
  private record Unit(char value, int rawStart, int rawEnd, boolean unicode) {}

  static ImmutableList<Replacement> findReplacements(
      ImmutableList<Tok> toks, Collection<Range<Integer>> ranges) {
    ImmutableList.Builder<Replacement> result = ImmutableList.builder();
    for (Tok tok : toks) {
      if (!tok.isToken()
          || (tok.kind() != TokenKind.STRINGLITERAL && tok.kind() != TokenKind.CHARLITERAL)) {
        continue;
      }
      String raw = tok.getOriginalText();
      if (raw.length() < 2 || raw.startsWith("\"\"\"")) {
        continue;
      }
      int start = tok.getPosition();
      int end = start + raw.length();
      Range<Integer> span = Range.closedOpen(start, end);
      if (ranges.stream()
          .noneMatch(r -> r.isConnected(span) && !r.intersection(span).isEmpty())) {
        continue;
      }
      String escaped = escape(raw.substring(1, raw.length() - 1));
      if (!escaped.equals(raw.substring(1, raw.length() - 1))) {
        result.add(Replacement.create(start, end, raw.charAt(0) + escaped + raw.charAt(0)));
      }
    }
    return result.build();
  }

  /// Escapes the body of a literal (without its delimiters).
  static String escape(String body) {
    List<Unit> units = translateUnicodeEscapes(body);
    StringBuilder out = new StringBuilder();
    for (int i = 0; i < units.size(); ) {
      Unit u = units.get(i);
      int next = i + 1;
      char value = u.value();
      boolean canonical = false;
      boolean escapeSequence = false;
      if (value == '\\' && i + 1 < units.size()) {
        escapeSequence = true;
        Unit n = units.get(i + 1);
        char c = n.value();
        int special = "btnfrs\"'\\".indexOf(c);
        if (special >= 0) {
          value = specialValue(c);
          next = i + 2;
          canonical = !u.unicode() && !n.unicode();
        } else if (c >= '0' && c <= '7') {
          int max = c <= '3' ? 3 : 2;
          int v = 0;
          int j = i + 1;
          while (j < units.size() && j - i <= max) {
            char d = units.get(j).value();
            if (d < '0' || d > '7') {
              break;
            }
            v = v * 8 + (d - '0');
            j++;
          }
          value = (char) v;
          next = j;
        } else {
          // Not an escape that is rewritten; keep it as is.
          out.append(body, u.rawStart(), n.rawEnd());
          i += 2;
          continue;
        }
      }
      String original = body.substring(u.rawStart(), units.get(next - 1).rawEnd());
      if (escapeSequence && canonical) {
        out.append(original);
      } else if (isSpecial(value) && (escapeSequence || value != '\\')) {
        out.append(specialEscape(value));
      } else if ((value == '"' || value == '\'') && (escapeSequence || u.unicode())) {
        out.append('\\').append(value);
      } else if (!escapeSequence
          && !u.unicode()
          && value != ' '
          && (Character.isWhitespace(value) || Character.isSpaceChar(value))) {
        out.append(String.format("\\u%04x", (int) value));
      } else {
        out.append(original);
      }
      i = next;
    }
    return out.toString();
  }

  private static boolean isSpecial(char c) {
    return c == '\b' || c == '\t' || c == '\n' || c == '\f' || c == '\r' || c == '\\';
  }

  private static char specialValue(char c) {
    return switch (c) {
      case 'b' -> '\b';
      case 't' -> '\t';
      case 'n' -> '\n';
      case 'f' -> '\f';
      case 'r' -> '\r';
      case 's' -> ' ';
      default -> c;
    };
  }

  private static String specialEscape(char c) {
    return switch (c) {
      case '\b' -> "\\b";
      case '\t' -> "\\t";
      case '\n' -> "\\n";
      case '\f' -> "\\f";
      case '\r' -> "\\r";
      default -> "\\\\";
    };
  }

  /// Translates Unicode escapes (JLS 3.3), remembering the raw span of every character.
  private static List<Unit> translateUnicodeEscapes(String s) {
    List<Unit> units = new ArrayList<>();
    int i = 0;
    int backslashes = 0;
    while (i < s.length()) {
      char c = s.charAt(i);
      if (c == '\\' && backslashes % 2 == 0 && i + 1 < s.length() && s.charAt(i + 1) == 'u') {
        int j = i + 1;
        while (j < s.length() && s.charAt(j) == 'u') {
          j++;
        }
        if (j + 4 <= s.length() && isHex(s, j, j + 4)) {
          units.add(new Unit((char) Integer.parseInt(s.substring(j, j + 4), 16), i, j + 4, true));
          i = j + 4;
          backslashes = 0;
          continue;
        }
      }
      backslashes = c == '\\' ? backslashes + 1 : 0;
      units.add(new Unit(c, i, i + 1, false));
      i++;
    }
    return units;
  }

  private static boolean isHex(String s, int from, int to) {
    for (int i = from; i < to; i++) {
      if (Character.digit(s.charAt(i), 16) < 0) {
        return false;
      }
    }
    return true;
  }

  private LiteralEscaper() {}
}
