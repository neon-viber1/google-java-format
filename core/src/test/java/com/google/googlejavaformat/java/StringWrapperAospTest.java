/*
 * Copyright 2026 Google Inc.
 *
 * Licensed under the Apache License, Version 2.0 (the "License"); you may not use this file except
 * in compliance with the License. You may obtain a copy of the License at
 *
 * http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software distributed under the License
 * is distributed on an "AS IS" BASIS, WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express
 * or implied. See the License for the specific language governing permissions and limitations under
 * the License.
 */

package com.google.googlejavaformat.java;

import static com.google.common.truth.Truth.assertThat;

import com.google.googlejavaformat.java.JavaFormatterOptions.Style;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.junit.runners.JUnit4;

/** Tests that reflowed long strings use the continuation indent of the selected style. */
@RunWith(JUnit4.class)
public class StringWrapperAospTest {

  private static final String TAIL =
      " asdfasdfasdfasdfasdfasdffasdfasdfasdfasdfasdfasdfasdfasdfasdfasdfasdfasdfasdfasdfasdfasdfasdfasd";

  private static final String INPUT =
      "public class Test {\n"
          + "  String s = \"asdfasdfasdfasdf"
          + TAIL
          + "\";\n"
          + "}\n";

  private static String format(Style style) throws Exception {
    Formatter formatter = new Formatter(JavaFormatterOptions.builder().style(style).build());
    return StringWrapper.wrap(100, formatter.formatSource(INPUT), formatter);
  }

  @Test
  public void aosp() throws Exception {
    assertThat(format(Style.AOSP))
        .isEqualTo(
            "public class Test {\n"
                + "    String s =\n"
                + "            \"asdfasdfasdfasdf\"\n"
                + "                    + \""
                + TAIL
                + "\";\n"
                + "}\n");
  }

  @Test
  public void google() throws Exception {
    assertThat(format(Style.GOOGLE))
        .isEqualTo(
            "public class Test {\n"
                + "  String s =\n"
                + "      \"asdfasdfasdfasdf\"\n"
                + "          + \""
                + TAIL
                + "\";\n"
                + "}\n");
  }
}
