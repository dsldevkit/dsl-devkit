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
package com.avaloq.tools.ddk.xtext.export.generator;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Locale;
import java.util.function.Supplier;

import org.eclipse.emf.ecore.EcorePackage;
import org.junit.jupiter.api.Test;

import com.avaloq.tools.ddk.xtext.expression.generator.GenModelUtilX;
import com.avaloq.tools.ddk.xtext.test.export.util.ExportTestUtil;


/**
 * Tests that the Java names the Export generator derives from model names do not depend on the default locale.
 */
@SuppressWarnings("nls")
public class GeneratedNamesLocaleTest {

  /** A locale in which {@code "i".toUpperCase()} is a dotted capital I. */
  private static final Locale TURKISH = Locale.of("tr", "TR");

  @Test
  public void testConstantName() {
    ExportGeneratorX generator = ExportTestUtil.getInstance().get(ExportGeneratorX.class);
    assertLocaleIndependent(() -> generator.constantName(EcorePackage.Literals.ECLASS__INTERFACE, EcorePackage.Literals.EATTRIBUTE));
  }

  @Test
  public void testClassifierIdLiteral() {
    GenModelUtilX genModelUtil = ExportTestUtil.getInstance().get(GenModelUtilX.class);
    assertLocaleIndependent(() -> genModelUtil.classifierIdLiteral(EcorePackage.Literals.EATTRIBUTE));
  }

  @Test
  public void testFeatureLiteralIdentifier() {
    GenModelUtilX genModelUtil = ExportTestUtil.getInstance().get(GenModelUtilX.class);
    assertLocaleIndependent(() -> genModelUtil.literalIdentifier(EcorePackage.Literals.ECLASS__INTERFACE));
  }

  private static void assertLocaleIndependent(final Supplier<String> name) {
    String expected = inLocale(Locale.ENGLISH, name);
    assertTrue(expected.contains("I"), "precondition: the name has a capital I: " + expected);
    assertEquals(expected, inLocale(TURKISH, name), "the name does not depend on the default locale");
  }

  private static String inLocale(final Locale locale, final Supplier<String> name) {
    Locale previous = Locale.getDefault();
    Locale.setDefault(locale);
    try {
      return name.get();
    } finally {
      Locale.setDefault(previous);
    }
  }

}
