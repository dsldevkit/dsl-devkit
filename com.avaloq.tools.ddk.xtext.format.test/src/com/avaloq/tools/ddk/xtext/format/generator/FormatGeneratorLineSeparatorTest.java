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

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

import java.util.List;
import java.util.Map;

import org.eclipse.xtext.generator.InMemoryFileSystemAccess;
import org.junit.jupiter.api.Test;

import com.avaloq.tools.ddk.xtext.test.format.util.FormatTestUtil;
import com.avaloq.tools.ddk.xtext.test.jupiter.AbstractXtextTest;
import com.google.common.collect.Lists;


/**
 * Tests that the text the Format generator produces does not depend on the line separator of the platform.
 */
@SuppressWarnings("nls")
public class FormatGeneratorLineSeparatorTest extends AbstractXtextTest {

  private static final String GRAMMAR = "Ls.xtext";
  private static final String FORMAT = "Ls.format";

  @Override
  protected FormatTestUtil getXtextTestUtil() {
    return FormatTestUtil.getInstance();
  }

  @Override
  protected List<String> getRequiredSourceFileNames() {
    return Lists.newArrayList(GRAMMAR, FORMAT);
  }

  @Override
  protected String getTestSourceFileName() {
    return FORMAT;
  }

  /**
   * Generates the formatters of the test format.
   *
   * @return the generated abstract formatter, never {@code null}
   */
  private String generateAbstractFormatter() {
    InMemoryFileSystemAccess fsa = new InMemoryFileSystemAccess();
    getXtextTestUtil().get(FormatGenerator.class).doGenerate(getTestSource(FORMAT).getXtextResource(), fsa);
    for (Map.Entry<String, CharSequence> file : fsa.getTextFiles().entrySet()) {
      if (file.getKey().endsWith("AbstractLsFormatter.java")) {
        String content = file.getValue().toString();
        assertTrue(content.contains("configModel("), "The abstract formatter should configure the rule Model:\n" + content);
        assertTrue(content.contains("configFindElements("), "The abstract formatter should configure the wildcard rule:\n" + content);
        return content;
      }
    }
    return fail("No abstract formatter among " + fsa.getTextFiles().keySet());
  }

  private static String separator() {
    return "line.separator=" + System.lineSeparator().replace("\r", "\\r").replace("\n", "\\n");
  }

  @Test
  public void testNoWhitespaceOnlyLine() {
    String[] lines = generateAbstractFormatter().split("\r\n|\r|\n", -1);
    for (int i = 0; i < lines.length; i++) {
      if (!lines[i].isEmpty() && lines[i].isBlank()) {
        String previous = i > 0 ? lines[i - 1].trim() : "";
        String next = i + 1 < lines.length ? lines[i + 1].trim() : "";
        fail("Line " + (i + 1) + " consists of whitespace only (" + separator() + "), following \"" + previous + "\" and followed by \"" + next + "\"");
      }
    }
  }

  @Test
  public void testNoCarriageReturn() {
    assertFalse(generateAbstractFormatter().contains("\r"), "The generated formatter contains carriage returns (" + separator() + ")");
  }

}
