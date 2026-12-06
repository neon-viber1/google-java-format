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

package com.google.googlejavaformat;

import com.google.common.base.CharMatcher;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/// The rules for normalizing and wrapping `//` comments, shared by the layout (which needs to know
/// how narrow a line comment can be made) and [CommentsHelper] implementations (which do the
/// wrapping), so that the two always agree on where a comment may be split.
public final class LineComments {

  private LineComments() {}

  private static final Pattern MISSING_SPACE_PREFIX =
      Pattern.compile("^(//+)[^\\s/]", Pattern.UNICODE_CHARACTER_CLASS);

  // Preserve special `//noinspection` and `//$NON-NLS-x$` comments used by IDEs, which cannot
  // contain leading spaces.
  private static final Pattern NO_SPACE_PREFIX =
      Pattern.compile("^//+(noinspection|\\$NON-NLS-\\d+\\$)");

  /// Adds the missing leading space to a line comment: `//foo` becomes `// foo`.
  public static String normalize(String line) {
    Matcher matcher = MISSING_SPACE_PREFIX.matcher(line);
    if (matcher.find() && !NO_SPACE_PREFIX.matcher(line).find()) {
      int length = matcher.group(1).length();
      return "/".repeat(length) + " " + line.substring(length);
    }
    return line;
  }

  /// Returns true for comments that are never wrapped, see <https://github.com/google/MOE>.
  public static boolean isNeverWrapped(String normalizedLine) {
    return normalizedLine.startsWith("// MOE:");
  }

  /// Returns the index at which to split a line comment so that the first part fits in `limit`
  /// columns, or -1 if it can't be split. Lines are split at the last breaking whitespace at or
  /// before `limit`, ignoring the leading `// `.
  public static int splitIndex(String line, int limit) {
    int idx = Math.min(limit, line.length() - 1);
    while (idx >= 2 && !CharMatcher.breakingWhitespace().matches(line.charAt(idx))) {
      idx--;
    }
    return idx <= 2 ? -1 : idx;
  }

  /// Returns the width of the first line of the narrowest wrapping of a line comment: the offset
  /// of the first place the comment may be split, or `-1` if it can't be wrapped.
  public static int minimumFirstLineWidth(String text) {
    String line = normalize(CharMatcher.whitespace().trimFrom(text));
    if (isNeverWrapped(line)) {
      return -1;
    }
    for (int i = 3; i < line.length(); i++) {
      if (CharMatcher.breakingWhitespace().matches(line.charAt(i))) {
        return i;
      }
    }
    return -1;
  }

  /// Wraps a normalized line comment into lines of at most `width` columns, where possible. The
  /// lines after the first are also `//` comments.
  public static List<String> wrap(String line, int width) {
    List<String> result = new ArrayList<>();
    while (line.length() > width) {
      int idx = splitIndex(line, width);
      if (idx == -1) {
        break;
      }
      result.add(line.substring(0, idx));
      line = "//" + line.substring(idx);
    }
    result.add(line);
    return result;
  }
}
