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

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.CharBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.Charset;
import java.nio.charset.CodingErrorAction;

import org.eclipse.core.resources.IFile;
import org.eclipse.core.resources.IResource;
import org.eclipse.core.runtime.CoreException;
import org.eclipse.core.runtime.IStatus;
import org.eclipse.core.runtime.Status;
import org.eclipse.jface.text.BadLocationException;
import org.eclipse.jface.text.Document;
import org.eclipse.jface.text.IDocument;
import org.eclipse.pde.core.plugin.IPluginModelBase;
import org.eclipse.pde.internal.core.text.plugin.PluginModel;
import org.eclipse.pde.internal.core.text.plugin.XMLTextChangeListener;
import org.eclipse.text.edits.MalformedTreeException;
import org.eclipse.text.edits.MultiTextEdit;
import org.eclipse.text.edits.TextEdit;

import com.avaloq.tools.ddk.check.ui.internal.Activator;


/**
 * Edits a {@code plugin.xml} file on the calling thread.
 * <p>
 * The changes are made to PDE's text model of the file and applied as text edits, as {@code PDEModelUtility} does when no editor is open, so the parts of
 * the file that do not change keep their formatting and comments. The edits are applied to a private copy of the content and not to the shared file buffer,
 * so this needs neither the UI thread nor a workbench and can run inside a build. An editor that has the file open sees the write as any other change on
 * disk.
 * </p>
 */
@SuppressWarnings("restriction")
final class PluginXmlEditor {

  /**
   * A change to the plug-in model of a {@code plugin.xml} file.
   */
  @FunctionalInterface
  interface Modification {
    /**
     * Changes the given model.
     *
     * @param model
     *          the model to change
     * @throws CoreException
     *           if the model cannot be changed
     */
    void apply(IPluginModelBase model) throws CoreException;
  }

  private static final String COULD_NOT_EDIT = "Could not edit "; //$NON-NLS-1$

  private PluginXmlEditor() {
    // static helpers only
  }

  /**
   * Applies modifications to the given {@code plugin.xml} file and writes the file if that changes its content.
   * <p>
   * The modifications are applied together, as one set of text edits. PDE rejects such a set if two of its edits overlap, which happens when one
   * modification changes an extension and a later one moves it. The modifications are then applied one after the other, each to the result of the previous
   * one.
   * </p>
   *
   * @param file
   *          the {@code plugin.xml} file, must exist
   * @param modifications
   *          the modifications to apply, in this order
   * @return {@code true} if the file was written
   * @throws CoreException
   *           if the file cannot be read, parsed, edited or written
   */
  static boolean modify(final IFile file, final Modification... modifications) throws CoreException {
    final Charset charset = getCharset(file);
    final String original = read(file, charset);
    String changed;
    try {
      changed = edit(original, file, charset, modifications);
    } catch (MalformedTreeException e) {
      if (modifications.length < 2) {
        throw new CoreException(error(COULD_NOT_EDIT + file.getFullPath(), e));
      }
      changed = original;
      for (Modification modification : modifications) {
        try {
          changed = edit(changed, file, charset, modification);
        } catch (MalformedTreeException ex) {
          throw new CoreException(error(COULD_NOT_EDIT + file.getFullPath(), ex)); // NOPMD PreserveStackTrace - the first failure only led here
        }
      }
    }
    if (changed.equals(original)) {
      return false;
    }
    file.setContents(new ByteArrayInputStream(encode(changed, charset, file)), IResource.FORCE | IResource.KEEP_HISTORY, null);
    return true;
  }

  /**
   * Applies modifications to the content of a {@code plugin.xml} file as one set of text edits.
   *
   * @param content
   *          the content to edit
   * @param file
   *          the file that the content belongs to
   * @param charset
   *          the charset of the file
   * @param modifications
   *          the modifications to apply
   * @return the edited content
   * @throws CoreException
   *           if the content cannot be parsed or edited
   * @throws MalformedTreeException
   *           if the text edits of the modifications overlap
   */
  private static String edit(final String content, final IFile file, final Charset charset, final Modification... modifications) throws CoreException {
    final IDocument document = new Document(content);
    final PluginModel model = new PluginModel(document, true);
    try {
      model.setUnderlyingResource(file);
      model.setCharset(charset);
      model.load();
      if (!model.isLoaded()) {
        throw new CoreException(error("Could not parse " + file.getFullPath(), null)); //$NON-NLS-1$
      }
      final XMLTextChangeListener listener = new XMLTextChangeListener(document);
      model.addModelChangedListener(listener);

      for (Modification modification : modifications) {
        modification.apply(model);
      }

      final TextEdit[] edits = listener.getTextOperations();
      if (edits.length > 0) {
        final MultiTextEdit edit = new MultiTextEdit();
        edit.addChildren(edits);
        edit.apply(document);
      }
      return document.get();
    } catch (BadLocationException e) {
      throw new CoreException(error(COULD_NOT_EDIT + file.getFullPath(), e));
    } finally {
      model.dispose();
    }
  }

  /**
   * Encodes the content, and fails instead of replacing a character that the charset of the file cannot represent.
   *
   * @param content
   *          the content to encode
   * @param charset
   *          the charset of the file
   * @param file
   *          the file, for the error message
   * @return the encoded content
   * @throws CoreException
   *           if the charset cannot represent the content
   */
  private static byte[] encode(final String content, final Charset charset, final IFile file) throws CoreException {
    try {
      ByteBuffer bytes = charset.newEncoder().onMalformedInput(CodingErrorAction.REPORT).onUnmappableCharacter(CodingErrorAction.REPORT).encode(CharBuffer.wrap(content));
      byte[] result = new byte[bytes.remaining()];
      bytes.get(result);
      return result;
    } catch (CharacterCodingException e) {
      throw new CoreException(error("Could not encode " + file.getFullPath() + " as " + charset, e)); //$NON-NLS-1$ //$NON-NLS-2$
    }
  }

  private static Charset getCharset(final IFile file) throws CoreException {
    String name = file.getCharset();
    try {
      return Charset.forName(name);
    } catch (IllegalArgumentException e) { // an illegal or unsupported charset name
      throw new CoreException(error("Unknown charset " + name + " of " + file.getFullPath(), e)); //$NON-NLS-1$ //$NON-NLS-2$
    }
  }

  private static String read(final IFile file, final Charset charset) throws CoreException {
    try (InputStream stream = file.getContents(true)) {
      return new String(stream.readAllBytes(), charset);
    } catch (IOException e) {
      throw new CoreException(error("Could not read " + file.getFullPath(), e)); //$NON-NLS-1$
    }
  }

  private static IStatus error(final String message, final Throwable cause) {
    return new Status(IStatus.ERROR, Activator.getPluginId(), IStatus.ERROR, message, cause);
  }

}
