/*
 * Copyright 2022 eBlocker Open Source UG (haftungsbeschraenkt)
 *
 * Licensed under the EUPL, Version 1.2 or - as soon they will be
 * approved by the European Commission - subsequent versions of the EUPL
 * (the "License"); You may not use this work except in compliance with
 * the License. You may obtain a copy of the License at:
 *
 *   https://joinup.ec.europa.eu/page/eupl-text-11-12
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" basis,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or
 * implied. See the License for the specific language governing
 * permissions and limitations under the License.
 */
package org.eblocker.server.common.data.backup;

import com.fasterxml.jackson.annotation.JsonProperty;

public class ConfigBackupReference {
    private String fileReference;
    private String password;
    private boolean passwordRequired;
    private String clientFileName;
    private Boolean allowUnsigned;
    private Boolean includeKeys;
    private Boolean signed;

    public ConfigBackupReference() {
    }

    public ConfigBackupReference(String fileReference, String password, boolean passwordRequired) {
        this.fileReference = fileReference;
        this.password = password;
        this.passwordRequired = passwordRequired;
    }

    public ConfigBackupReference(String fileReference, String password, boolean passwordRequired,
                                 Boolean allowUnsigned, Boolean includeKeys) {
        this.fileReference = fileReference;
        this.password = password;
        this.passwordRequired = passwordRequired;
        this.allowUnsigned = allowUnsigned;
        this.includeKeys = includeKeys;
    }

    @JsonProperty
    public String getFileReference() {
        return fileReference;
    }

    public void setFileReference(String fileReference) {
        this.fileReference = fileReference;
    }

    @JsonProperty
    public String getPassword() {
        return password;
    }

    public void setPassword(String password) {
        this.password = password;
    }

    @JsonProperty
    public boolean isPasswordRequired() {
        return passwordRequired;
    }

    public void setPasswordRequired(boolean passwordRequired) {
        this.passwordRequired = passwordRequired;
    }

    /**
     * The client filename is only meaningful for the user.
     * It is useful for the event log.
     * @return
     */
    @JsonProperty
    public String getClientFileName() {
        return clientFileName;
    }

    public void setClientFileName(String clientFileName) {
        this.clientFileName = clientFileName;
    }

    /**
     * Whether an unsigned legacy backup (v1-v5) may be verified/imported.
     * Defaults to false.
     */
    @JsonProperty
    public boolean isAllowUnsigned() {
        return Boolean.TRUE.equals(allowUnsigned);
    }

    public void setAllowUnsigned(Boolean allowUnsigned) {
        this.allowUnsigned = allowUnsigned;
    }

    /**
     * Whether keys/secrets should be decrypted and imported.
     * Defaults to true if the field is missing in JSON.
     */
    @JsonProperty
    public boolean isIncludeKeys() {
        return includeKeys == null || includeKeys;
    }

    public void setIncludeKeys(Boolean includeKeys) {
        this.includeKeys = includeKeys;
    }

    /**
     * Whether the uploaded/exported backup is signed (response only).
     */
    @JsonProperty
    public boolean isSigned() {
        return Boolean.TRUE.equals(signed);
    }

    public void setSigned(boolean signed) {
        this.signed = signed;
    }
}
