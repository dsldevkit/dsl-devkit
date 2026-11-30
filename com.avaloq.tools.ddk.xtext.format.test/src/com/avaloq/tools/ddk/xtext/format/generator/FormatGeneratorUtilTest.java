/*******************************************************************************
 * Copyright (c) 2026 Avaloq Group AG and others.
 * All rights reserved. This program and the accompanying materials
 * are made available under the terms of the Eclipse Public License v1.0
 * which accompanies this distribution, and is available at
 * http://www.eclipse.org/legal/epl-v10.html
 *
 * Contributors:
 *     Avaloq Group AG - initial API and implementation
 *******************************************************************************/
package com.avaloq.tools.ddk.xtext.format.generator;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;


/**
 * Tests for {@link FormatGeneratorUtil}.
 */
@SuppressWarnings("nls")
public class FormatGeneratorUtilTest {

  private static final String TEXT = "a\nb";

  @Test
  public void testStripTrailingLineBreak() {
    assertEquals(TEXT, FormatGeneratorUtil.stripTrailingLineBreak(TEXT + "\n"), "LF");
    assertEquals(TEXT, FormatGeneratorUtil.stripTrailingLineBreak(TEXT + "\r\n"), "CRLF");
    assertEquals(TEXT, FormatGeneratorUtil.stripTrailingLineBreak(TEXT + "\r"), "CR");
    assertEquals(TEXT, FormatGeneratorUtil.stripTrailingLineBreak(TEXT), "No trailing line break");
    assertEquals(TEXT + "\n", FormatGeneratorUtil.stripTrailingLineBreak(TEXT + "\n\n"), "Only one line break is removed");
    assertEquals("", FormatGeneratorUtil.stripTrailingLineBreak(""), "Empty text");
  }

}
