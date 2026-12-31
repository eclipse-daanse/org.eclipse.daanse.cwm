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
/**
 * Where the data of a catalog lies, with CWM Foundation SoftwareDeployment:
 * {@link org.eclipse.daanse.cwm.model.daanse.deployment.Deployments} builds and reads the connections of the OLAP
 * server, {@link org.eclipse.daanse.cwm.model.daanse.deployment.DeploymentStereotypes} states what a connection with a
 * JDBC URL carries, {@link org.eclipse.daanse.cwm.model.daanse.deployment.DeploymentValidator} checks the form.
 */
@org.osgi.annotation.bundle.Export
@org.osgi.annotation.versioning.Version("0.0.1")
package org.eclipse.daanse.cwm.model.daanse.deployment;
