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
package com.avaloq.tools.ddk.xtext.generator.ecore;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.mock;

import org.eclipse.xtext.Grammar;
import org.eclipse.xtext.XtextFactory;
import org.eclipse.xtext.xtext.generator.CodeConfig;
import org.eclipse.xtext.xtext.generator.IXtextGeneratorLanguage;
import org.eclipse.xtext.xtext.generator.model.project.IXtextProjectConfig;
import org.junit.jupiter.api.Test;

import com.google.inject.Guice;


/**
 * Tests that {@link EcoreGeneratorFragment2} generates EMF model code with the workflow's line delimiter.
 */
@SuppressWarnings("nls")
public class EcoreGeneratorFragment2Test {

  @Test
  public void testUnixLineDelimiter() {
    assertLineDelimiter("\n");
  }

  @Test
  public void testWindowsLineDelimiter() {
    assertLineDelimiter("\r\n");
  }

  private void assertLineDelimiter(final String lineDelimiter) {
    CodeConfig codeConfig = new CodeConfig();
    codeConfig.setLineDelimiter(lineDelimiter);
    EcoreGeneratorFragment2 fragment = new EcoreGeneratorFragment2();
    fragment.initialize(Guice.createInjector(binder -> {
      binder.bind(CodeConfig.class).toInstance(codeConfig);
      binder.bind(Grammar.class).toInstance(XtextFactory.eINSTANCE.createGrammar());
      binder.bind(IXtextProjectConfig.class).toInstance(mock(IXtextProjectConfig.class));
      binder.bind(IXtextGeneratorLanguage.class).toInstance(mock(IXtextGeneratorLanguage.class));
    }));

    assertEquals(lineDelimiter, fragment.createEcoreGenerator().getLineDelimiter(), "the EMF generator uses the workflow's line delimiter");
  }

}
