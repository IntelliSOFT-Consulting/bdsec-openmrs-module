package org.openmrs.module.odooconnector.web;

import java.io.InputStream;
import java.lang.reflect.Proxy;
import javax.servlet.http.HttpServletRequest;
import javax.xml.parsers.DocumentBuilderFactory;

import org.junit.Test;
import org.springframework.util.AntPathMatcher;
import org.springframework.web.servlet.HandlerMapping;
import org.w3c.dom.NodeList;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class BillingPaymentGateInterceptorTest {

	private static final String SAVE = "/rest/v1/bahmnicore/bahmniencounter";

	@Test
	public void springRegistrationCoversActualBahmniSave() throws Exception {
		try (InputStream stream = getClass().getResourceAsStream("/webModuleApplicationContext.xml")) {
			NodeList patterns = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(stream)
			        .getElementsByTagName("value");
			AntPathMatcher matcher = new AntPathMatcher();
			boolean mapped = false;
			for (int i = 0; i < patterns.getLength(); i++) {
				mapped |= matcher.match(patterns.item(i).getTextContent().trim(), SAVE);
			}
			assertTrue(mapped);
		}
		assertTrue(BillingPaymentGateInterceptor.isBahmniSave(request("POST", SAVE)));
		assertTrue(BillingPaymentGateInterceptor.isBahmniSave(request("POST", SAVE + "/")));
	}

	@Test
	public void lookupsAndNonBahmniPathsDoNotActivateTheNewGate() {
		assertFalse(BillingPaymentGateInterceptor.isBahmniSave(request("POST", SAVE + "/find")));
		assertFalse(BillingPaymentGateInterceptor.isBahmniSave(request("GET", SAVE)));
		assertFalse(BillingPaymentGateInterceptor.isBahmniSave(request("POST", "/rest/v1/encounter")));
	}
    @Test
    public void actualEndpointActivatesTheGateWithoutReadingRequestParametersOrBody() throws Exception {
        BillingPaymentGateInterceptor interceptor = new BillingPaymentGateInterceptor();
        HttpServletRequest request = request("POST", SAVE);
        try {
            assertTrue(interceptor.preHandle(request, null, null));
        }
        finally {
            interceptor.afterCompletion(request, null, null, null);
        }
    }

    private HttpServletRequest request(String method, String route) {
        return (HttpServletRequest) Proxy.newProxyInstance(getClass().getClassLoader(),
            new Class<?>[] {HttpServletRequest.class}, (proxy, call, arguments) -> {
                if ("getMethod".equals(call.getName())) {
                    return method;
                }
                if ("getContextPath".equals(call.getName())) {
                    return "/openmrs";
                }
                if ("getRequestURI".equals(call.getName())) {
                    return "/openmrs/ws" + route;
                }
                if ("getAttribute".equals(call.getName())
                        && HandlerMapping.BEST_MATCHING_PATTERN_ATTRIBUTE.equals(arguments[0])) {
                    return route;
                }
                throw new AssertionError("Unexpected request access: " + call.getName());
            });
    }
}
