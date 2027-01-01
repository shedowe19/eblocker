package org.eblocker.server.common.recorder;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonProperty;

/**
 * Rule/list/profile attribution of a filter decision. Only identifiers and
 * bounded names are stored, never request content.
 */
public final class DeviceEventRule {

    private final String type;
    private final String ruleId;
    private final Integer listId;
    private final String listName;
    private final Integer profileId;

    @JsonCreator
    public DeviceEventRule(@JsonProperty("type") String type,
                           @JsonProperty("ruleId") String ruleId,
                           @JsonProperty("listId") Integer listId,
                           @JsonProperty("listName") String listName,
                           @JsonProperty("profileId") Integer profileId) {
        this.type = DeviceEventSanitizer.token(type, 64);
        this.ruleId = DeviceEventSanitizer.text(ruleId, 512);
        this.listId = listId;
        this.listName = DeviceEventSanitizer.text(listName, 200);
        this.profileId = profileId;
    }

    public String getType() {
        return type;
    }

    public String getRuleId() {
        return ruleId;
    }

    public Integer getListId() {
        return listId;
    }

    public String getListName() {
        return listName;
    }

    public Integer getProfileId() {
        return profileId;
    }
}
