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
package com.avaloq.tools.ddk.xtext.util;

import static org.junit.jupiter.api.Assertions.assertFalse;

import java.util.Locale;

import org.junit.jupiter.api.Test;


/**
 * Tests for {@link BuilderParticipantSettings}.
 */
@SuppressWarnings("nls")
public class BuilderParticipantSettingsTest {

  private static final String LANGUAGE = "com.avaloq.tools.ddk.xtext.util.BuilderParticipantSettingsTest.Language";

  @Test
  public void testDisabledInTurkishLocale() {
    Locale defaultLocale = Locale.getDefault();
    System.setProperty(LANGUAGE, "disabled");
    try {
      Locale.setDefault(Locale.of("tr", "TR"));
      assertFalse(BuilderParticipantSettings.isBuilderParticipantEnabled(LANGUAGE), "\"disabled\" disables the builder participant in a Turkish locale");
    } finally {
      Locale.setDefault(defaultLocale);
      System.clearProperty(LANGUAGE);
    }
  }

}
