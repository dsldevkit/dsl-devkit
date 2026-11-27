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

import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

import org.eclipse.core.resources.IFile;
import org.eclipse.core.runtime.CoreException;
import org.eclipse.pde.core.IBaseModel;
import org.eclipse.pde.core.plugin.IPluginModelBase;
import org.eclipse.pde.internal.core.ibundle.IBundlePluginModelBase;
import org.eclipse.pde.internal.core.text.AbstractEditingModel;
import org.eclipse.pde.internal.ui.editor.context.InputContext;
import org.eclipse.pde.internal.ui.editor.context.InputContextManager;
import org.eclipse.pde.internal.ui.editor.plugin.ManifestEditor;
import org.eclipse.pde.internal.ui.util.PDEModelUtility;
import org.eclipse.ui.PlatformUI;


/**
 * Edits the {@code plugin.xml} of a project in its open plug-in manifest editor, if that editor has unsaved changes.
 * <p>
 * Saving the manifest editor overwrites the file without asking. An edit written to the file while the editor has unsaved changes would therefore be lost
 * with the next save. Such an edit goes into the editor's model instead, as {@code PDEModelUtility} does for an open editor, and reaches the file when the
 * user saves. Nothing is saved here, so a running build is not interrupted.
 * </p>
 */
@SuppressWarnings("restriction")
final class OpenManifestEditor {

  private OpenManifestEditor() {
    // static helpers only
  }

  /**
   * Applies modifications to the model of the project's open plug-in manifest editor, if there is one and it has unsaved changes.
   *
   * @param file
   *          the {@code plugin.xml} file
   * @param modifications
   *          the modifications to apply, in this order
   * @return {@code true} if the modifications were applied to the editor, {@code false} if the caller has to edit the file
   * @throws CoreException
   *           if the model cannot be changed
   */
  static boolean modifyIfUnsaved(final IFile file, final PluginXmlEditor.Modification... modifications) throws CoreException {
    if (PDEModelUtility.getOpenManifestEditor(file.getProject()) == null) {
      return false; // the usual case, decided without the UI thread
    }
    final AtomicBoolean modified = new AtomicBoolean();
    final AtomicReference<CoreException> failure = new AtomicReference<>();
    PlatformUI.getWorkbench().getDisplay().syncExec(() -> {
      try {
        modified.set(modifyOnUiThread(file, modifications));
      } catch (CoreException e) {
        failure.set(e);
      }
    });
    if (failure.get() != null) {
      throw failure.get();
    }
    return modified.get();
  }

  private static boolean modifyOnUiThread(final IFile file, final PluginXmlEditor.Modification... modifications) throws CoreException {
    ManifestEditor editor = PDEModelUtility.getOpenManifestEditor(file.getProject());
    if (editor == null || !editor.isDirty()) {
      return false;
    }
    IBaseModel model = editor.getAggregateModel();
    if (model instanceof IBundlePluginModelBase bundlePluginModel) {
      model = bundlePluginModel.getExtensionsModel();
    }
    if (!(model instanceof AbstractEditingModel) || !(model instanceof IPluginModelBase pluginModel)) {
      return false;
    }
    for (PluginXmlEditor.Modification modification : modifications) {
      modification.apply(pluginModel);
    }
    InputContextManager manager = editor.getContextManager();
    InputContext context = manager == null ? null : manager.findContext(file);
    if (context != null) {
      context.flushEditorInput();
    }
    return true;
  }

}
