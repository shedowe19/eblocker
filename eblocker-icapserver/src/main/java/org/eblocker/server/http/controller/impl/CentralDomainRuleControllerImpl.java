package org.eblocker.server.http.controller.impl;

import com.google.inject.Inject;
import com.google.inject.Singleton;
import org.eblocker.server.http.controller.CentralDomainRuleController;
import org.eblocker.server.http.model.CentralDomainRulePreview;
import org.eblocker.server.http.model.CentralDomainRuleRequest;
import org.eblocker.server.http.model.CentralDomainRuleUndoResponse;
import org.eblocker.server.http.model.CentralDomainRuleView;
import org.eblocker.server.http.service.CentralDomainRuleService;
import org.eblocker.server.http.web.Request;
import org.eblocker.server.http.web.Response;
import org.eblocker.server.http.web.exception.BadRequestException;

import java.util.List;

@Singleton
public class CentralDomainRuleControllerImpl implements CentralDomainRuleController {

    private final CentralDomainRuleService service;

    @Inject
    public CentralDomainRuleControllerImpl(CentralDomainRuleService service) {
        this.service = service;
    }

    @Override
    public List<CentralDomainRuleView> listRules(Request request, Response response) {
        return service.listRules();
    }

    @Override
    public CentralDomainRulePreview previewRule(Request request, Response response) {
        return service.preview(request.getBodyAs(CentralDomainRuleRequest.class, "REQUEST_REQUIRED"));
    }

    @Override
    public CentralDomainRuleView applyRule(Request request, Response response) {
        return service.apply(request.getBodyAs(CentralDomainRuleRequest.class, "REQUEST_REQUIRED"));
    }

    @Override
    public CentralDomainRuleView deleteRule(Request request, Response response) {
        return service.delete(getRuleId(request));
    }

    @Override
    public CentralDomainRuleUndoResponse undoRule(Request request, Response response) {
        return service.undo(getRuleId(request));
    }

    private int getRuleId(Request request) {
        String id = request.getHeader("id");
        if (id == null || id.isBlank()) {
            throw new BadRequestException("RULE_ID_REQUIRED");
        }
        try {
            return Integer.parseInt(id);
        } catch (NumberFormatException e) {
            throw new BadRequestException("INVALID_RULE_ID");
        }
    }
}
