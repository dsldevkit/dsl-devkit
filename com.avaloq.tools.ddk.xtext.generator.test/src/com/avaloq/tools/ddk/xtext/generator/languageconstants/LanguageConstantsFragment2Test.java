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
package com.avaloq.tools.ddk.xtext.generator.languageconstants;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.util.Locale;

import org.eclipse.xtext.Grammar;
import org.eclipse.xtext.XtextFactory;
import org.eclipse.xtext.xtext.generator.IXtextGeneratorLanguage;
import org.eclipse.xtext.xtext.generator.XtextGeneratorNaming;
import org.eclipse.xtext.xtext.generator.model.FileAccessFactory;
import org.eclipse.xtext.xtext.generator.model.project.IXtextProjectConfig;
import org.junit.jupiter.api.Test;

import com.google.inject.Guice;


/**
 * Tests that {@link LanguageConstantsFragment2} derives names that do not depend on the default locale.
 */
@SuppressWarnings("nls")
public class LanguageConstantsFragment2Test {

  @Test
  public void testDefaultFileExtensionInTurkishLocale() {
    Grammar grammar = XtextFactory.eINSTANCE.createGrammar();
    grammar.setName("com.example.Item");
    IXtextGeneratorLanguage language = mock(IXtextGeneratorLanguage.class);
    when(language.getGrammar()).thenReturn(grammar);
    LanguageConstantsFragment2 fragment = new LanguageConstantsFragment2();
    Guice.createInjector(binder -> {
      binder.bind(Grammar.class).toInstance(grammar);
      binder.bind(IXtextGeneratorLanguage.class).toInstance(language);
      binder.bind(IXtextProjectConfig.class).toInstance(mock(IXtextProjectConfig.class));
      binder.bind(FileAccessFactory.class).toInstance(mock(FileAccessFactory.class));
      binder.bind(XtextGeneratorNaming.class).toInstance(mock(XtextGeneratorNaming.class));
    }).injectMembers(fragment);

    Locale previous = Locale.getDefault();
    Locale.setDefault(Locale.of("tr", "TR"));
    try {
      assertEquals("item", fragment.getPreferredFileExtension(), "the default file extension does not depend on the default locale");
    } finally {
      Locale.setDefault(previous);
    }
  }

}
