/*******************************************************************************
 * Copyright (c) 2016 Avaloq Group AG and others.
 * All rights reserved. This program and the accompanying materials
 * are made available under the terms of the Eclipse Public License v1.0
 * which accompanies this distribution, and is available at
 * http://www.eclipse.org/legal/epl-v10.html
 *
 * Contributors:
 *     Avaloq Group AG - initial API and implementation
 *******************************************************************************/
package com.avaloq.tools.ddk.xtext.scoping;

import java.util.Collection;
import java.util.function.Function;

import org.apache.logging.log4j.LogManager;
import org.eclipse.emf.ecore.EObject;
import org.eclipse.emf.ecore.util.EcoreUtil;
import org.eclipse.xtext.naming.QualifiedName;
import org.eclipse.xtext.resource.IEObjectDescription;


/**
 * A name function maps IEObjectDescriptions or EObjects to names.
 */
public interface INameFunction extends Function<EObject, QualifiedName> {

  /**
   * Additional apply method for IEObjectDescriptions.
   *
   * @param from
   *          The IEObjectDescription
   * @return The name.
   */
  default QualifiedName apply(final IEObjectDescription from) {
    LogManager.getLogger(INameFunction.class).warn("No explicit name function for description {} of type {}", from.getEObjectURI(), //$NON-NLS-1$
        EcoreUtil.getURI(from.getEClass()));
    return from.getName();
  }

  /**
   * Returns the export names under which the objects named {@code name} by this function are exported, so that a {@link ContainerBasedScope}
   * can look them up instead of enumerating all its objects when {@code name} is not an export name.
   * <p>
   * The result must include the export name of every object that this function names {@code name}, except {@code name} itself, which the
   * scope looks up anyway. A case insensitive scope passes {@code name} in lower case, and the result must then include the export name of
   * every object that this function names {@code name} ignoring case. The result may include other names: the scope applies this function to
   * the objects found and keeps only those named {@code name}. The scope looks up the names with its own case sensitivity, so a case
   * insensitive scope needs no case variants.
   * </p>
   *
   * @param name
   *          the name looked up, in lower case if the scope is case insensitive, must not be {@code null}
   * @return the candidate export names, or {@code null} if they are not known, in which case the scope enumerates its objects
   */
  @SuppressWarnings("PMD.ReturnEmptyCollectionRatherThanNull") // unknown candidates differ from no candidates
  default Collection<QualifiedName> candidateExportNames(final QualifiedName name) {
    return null;
  }

}
