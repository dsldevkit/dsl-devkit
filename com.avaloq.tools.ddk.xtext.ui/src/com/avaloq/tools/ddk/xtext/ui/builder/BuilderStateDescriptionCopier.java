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
package com.avaloq.tools.ddk.xtext.ui.builder;

import org.eclipse.xtext.builder.builderState.BuilderStateUtil;
import org.eclipse.xtext.resource.IEObjectDescription;
import org.eclipse.xtext.resource.IReferenceDescription;
import org.eclipse.xtext.resource.IResourceDescription;

import com.avaloq.tools.ddk.xtext.builder.IDescriptionCopier;


/**
 * Implementation of {@link IDescriptionCopier} which uses the Xtext default {@link BuilderStateUtil} helper, for an index that must hold objects of Xtext's
 * builder state model.
 */
public class BuilderStateDescriptionCopier implements IDescriptionCopier {

  @Override
  public IResourceDescription copy(final IResourceDescription desc) {
    return BuilderStateUtil.create(desc);
  }

  @Override
  public IEObjectDescription copy(final IEObjectDescription desc) {
    return BuilderStateUtil.create(desc);
  }

  @Override
  public IReferenceDescription copy(final IReferenceDescription desc) {
    return BuilderStateUtil.create(desc);
  }

}
