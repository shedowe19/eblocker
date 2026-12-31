package org.eblocker.server.http.controller;

import org.eblocker.server.http.model.CentralDomainRulePreview;
import org.eblocker.server.http.model.CentralDomainRuleRequest;
import org.eblocker.server.http.model.CentralDomainRuleUndoResponse;
import org.eblocker.server.http.model.CentralDomainRuleView;
import org.eblocker.server.http.web.Request;
import org.eblocker.server.http.web.Response;

import java.util.List;

public interface CentralDomainRuleController {

    List<CentralDomainRuleView> listRules(Request request, Response response);

    CentralDomainRulePreview previewRule(Request request, Response response);

    CentralDomainRuleView applyRule(Request request, Response response);

    CentralDomainRuleView deleteRule(Request request, Response response);

    CentralDomainRuleUndoResponse undoRule(Request request, Response response);
}
