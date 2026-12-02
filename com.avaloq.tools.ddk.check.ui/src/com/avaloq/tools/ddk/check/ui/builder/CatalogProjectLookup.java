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
package com.avaloq.tools.ddk.check.ui.builder;

import org.eclipse.core.resources.IProject;
import org.eclipse.core.resources.ResourcesPlugin;
import org.eclipse.core.runtime.Path;
import org.eclipse.emf.common.util.URI;
import org.eclipse.xtext.ui.resource.IStorage2UriMapper;

import com.avaloq.tools.ddk.xtext.ui.util.RuntimeProjectUtil;
import com.google.inject.Inject;


/**
 * Finds the project of a catalog, also when the catalog has been deleted.
 */
class CatalogProjectLookup {

  @Inject
  private IStorage2UriMapper mapper;

  /**
   * Gets the project of a catalog.
   *
   * @param uri
   *          the URI of the catalog
   * @return the project, or {@code null} if there is none or the catalog is deleted and its project is not accessible
   */
  IProject getProject(final URI uri) {
    IProject project = RuntimeProjectUtil.getProject(uri, mapper);
    if (project == null && uri.isPlatformResource()) { // a deleted file has no storage
      IProject deletedFrom = ResourcesPlugin.getWorkspace().getRoot().getProject(new Path(uri.toPlatformString(true)).segment(0));
      return deletedFrom.isAccessible() ? deletedFrom : null;
    }
    return project;
  }

}
