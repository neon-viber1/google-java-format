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

import static com.google.common.truth.Truth.assertThat;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.junit.runners.JUnit4;

@RunWith(JUnit4.class)
public class LineCommentsTest {

  @Test
  public void minimumFirstLineWidth_isOffsetOfFirstSplitPoint() {
    assertThat(LineComments.minimumFirstLineWidth("// foo bar baz")).isEqualTo(6);
    assertThat(LineComments.minimumFirstLineWidth("//foo bar baz")).isEqualTo(6);
  }

  @Test
  public void minimumFirstLineWidth_sameAfterWrapping() {
    String text = "// one two three four five";
    String wrapped = LineComments.wrap(text, 12).get(0);
    assertThat(LineComments.minimumFirstLineWidth(wrapped))
        .isEqualTo(LineComments.minimumFirstLineWidth(text));
  }

  @Test
  public void minimumFirstLineWidth_unwrappable() {
    assertThat(LineComments.minimumFirstLineWidth("// foo")).isEqualTo(-1);
    assertThat(LineComments.minimumFirstLineWidth("// MOE: foo bar")).isEqualTo(-1);
  }

  @Test
  public void wrap() {
    assertThat(LineComments.wrap("// one two three four", 13))
        .containsExactly("// one two", "// three four")
        .inOrder();
    // A word that is too long is not split, and nor is the line after it.
    assertThat(LineComments.wrap("// onetwothreefour five", 8))
        .containsExactly("// onetwothreefour five");
    assertThat(LineComments.wrap("// one twothreefour five", 8))
        .containsExactly("// one", "// twothreefour five")
        .inOrder();
  }
}
