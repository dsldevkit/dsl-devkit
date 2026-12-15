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
package com.avaloq.tools.ddk.xtext.builder;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertSame;

import java.util.List;
import java.util.Map;

import org.eclipse.emf.common.util.URI;
import org.eclipse.emf.ecore.EClass;
import org.eclipse.emf.ecore.EObject;
import org.eclipse.emf.ecore.EcoreFactory;
import org.eclipse.emf.ecore.resource.Resource;
import org.eclipse.emf.ecore.resource.impl.ResourceImpl;
import org.eclipse.xtext.naming.QualifiedName;
import org.eclipse.xtext.resource.EObjectDescription;
import org.eclipse.xtext.resource.IEObjectDescription;
import org.eclipse.xtext.resource.IResourceDescription;
import org.junit.jupiter.api.Test;

import com.avaloq.tools.ddk.xtext.resource.SimpleResourceDescription;
import com.avaloq.tools.ddk.xtext.ui.builder.BuilderStateDescriptionCopier;
import com.google.common.collect.Iterables;


/**
 * Tests that {@link BuilderStateDescriptionCopier} copies into Xtext's builder state model.
 */
@SuppressWarnings("nls")
public class BuilderStateDescriptionCopierTest {

  private static final URI RESOURCE_URI = URI.createURI("platform:/resource/project/model.ecore");

  @Test
  public void testCopiesIntoBuilderStateModel() {
    EClass object = EcoreFactory.eINSTANCE.createEClass();
    object.setName("Base");
    Resource resource = new ResourceImpl(RESOURCE_URI);
    resource.getContents().add(object);
    QualifiedName name = QualifiedName.create("model", "Base");
    IResourceDescription source = new SimpleResourceDescription(RESOURCE_URI, List.of(EObjectDescription.create(name, object, Map.of("key", "value"))));
    IDescriptionCopier copier = new BuilderStateDescriptionCopier();

    IResourceDescription copy = copier.copy(source);

    assertInstanceOf(EObject.class, copy, "the copy is an object of the builder state model");
    assertSame(copy, copier.copy(copy), "a copy is not copied again");
    assertEquals(RESOURCE_URI, copy.getURI(), "the URI is copied");
    IEObjectDescription copiedObject = Iterables.getOnlyElement(copy.getExportedObjects());
    assertInstanceOf(EObject.class, copiedObject, "the exported object is an object of the builder state model");
    assertEquals(name, copiedObject.getName(), "the name is copied");
    assertEquals(RESOURCE_URI.appendFragment("/"), copiedObject.getEObjectURI(), "the EObject URI is copied");
    assertEquals("value", copiedObject.getUserData("key"), "the user data is copied");
  }

}
