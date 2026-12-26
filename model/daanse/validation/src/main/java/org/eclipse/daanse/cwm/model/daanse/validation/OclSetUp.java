/*
 * Copyright (c) 2026 Contributors to the Eclipse Foundation.
 *
 * This program and the accompanying materials are made
 * available under the terms of the Eclipse Public License 2.0
 * which is available at https://www.eclipse.org/legal/epl-2.0/
 *
 * SPDX-License-Identifier: EPL-2.0
 *
 * Contributors:
 *   Stefan Bischof (bipolis.org) - initial
 */
package org.eclipse.daanse.cwm.model.daanse.validation;

import org.eclipse.emf.ecore.EValidator;
import org.eclipse.ocl.common.OCLConstants;
import org.eclipse.ocl.ecore.delegate.DelegateDomain;
import org.eclipse.ocl.ecore.delegate.OCLDelegateDomain;
import org.eclipse.ocl.ecore.delegate.OCLDelegateDomainFactory;

/**
 * The classic Eclipse OCL as the delegate of the invariants the metamodels write in OCL, installed once for the Java
 * machine. Outside Eclipse no plugin registry installs it, and the generated packages look their delegate domain up
 * globally. Every check of invariants installs it before it evaluates one ({@link Findings#ofInvariants},
 * {@link Findings#alone}), so no validator installs it while another thread evaluates.
 */
public final class OclSetUp {

    private static volatile boolean installed;

    private OclSetUp() {
    }

    /** Installs the delegate the first time it is asked for, and does nothing after. */
    public static void install() {
        if (installed) {
            return;
        }
        synchronized (OclSetUp.class) {
            if (installed) {
                return;
            }
            if (EValidator.ValidationDelegate.Registry.INSTANCE
                    .getValidationDelegate(OCLConstants.OCL_DELEGATE_URI) == null) {
                OCLDelegateDomain.initialize(null);
            }
            DelegateDomain.Factory.Registry.INSTANCE.putIfAbsent(OCLConstants.OCL_DELEGATE_URI_LPG,
                    new OCLDelegateDomainFactory());
            installed = true;
        }
    }
}
