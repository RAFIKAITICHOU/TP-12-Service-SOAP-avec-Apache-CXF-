package com.acme.cxf;

import com.acme.cxf.api.HelloService;
import com.acme.cxf.impl.HelloServiceImpl;
import com.acme.cxf.model.Person;
import com.acme.cxf.security.UTPasswordCallback;
import jakarta.xml.ws.Service;
import jakarta.xml.ws.soap.SOAPFaultException;
import org.apache.cxf.endpoint.Client;
import org.apache.cxf.endpoint.Server;
import org.apache.cxf.frontend.ClientProxy;
import org.apache.cxf.jaxws.JaxWsServerFactoryBean;
import org.apache.cxf.ws.security.wss4j.WSS4JInInterceptor;
import org.apache.cxf.ws.security.wss4j.WSS4JOutInterceptor;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import javax.xml.namespace.QName;
import java.io.IOException;
import java.net.ServerSocket;
import java.net.URI;
import java.net.URL;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.HashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class HelloServiceTest {

    private static final QName SERVICE_QNAME = new QName("http://api.cxf.acme.com/", "HelloService");

    private static String baseUrl;
    private static String secureUrl;
    private static Server server;
    private static Server secureServer;

    @BeforeAll
    static void startServers() throws IOException {
        int port;
        try (ServerSocket socket = new ServerSocket(0)) {
            port = socket.getLocalPort();
        }
        baseUrl = "http://localhost:" + port + "/services/hello";
        secureUrl = "http://localhost:" + port + "/services/hello-secure";

        JaxWsServerFactoryBean factory = new JaxWsServerFactoryBean();
        factory.setServiceClass(HelloServiceImpl.class);
        factory.setAddress(baseUrl);
        server = factory.create();

        Map<String, Object> inProps = new HashMap<>();
        inProps.put("action", "UsernameToken");
        inProps.put("passwordType", "PasswordText");
        inProps.put("passwordCallbackRef", new UTPasswordCallback(Map.of("student", "secret123")));

        JaxWsServerFactoryBean secureFactory = new JaxWsServerFactoryBean();
        secureFactory.setServiceClass(HelloServiceImpl.class);
        secureFactory.setAddress(secureUrl);
        secureServer = secureFactory.create();
        secureServer.getEndpoint().getInInterceptors().add(new WSS4JInInterceptor(inProps));
    }

    @AfterAll
    static void stopServers() {
        if (server != null) {
            server.destroy();
        }
        if (secureServer != null) {
            secureServer.destroy();
        }
    }

    @Test
    void wsdlShouldBeAccessibleAndValid() throws Exception {
        HttpClient httpClient = HttpClient.newHttpClient();
        HttpRequest request = HttpRequest.newBuilder(URI.create(baseUrl + "?wsdl")).GET().build();
        HttpResponse<String> response = httpClient.send(request, HttpResponse.BodyHandlers.ofString());

        assertEquals(200, response.statusCode());
        String wsdl = response.body();
        assertTrue(wsdl.contains("SayHello"));
        assertTrue(wsdl.contains("FindPerson"));
        assertTrue(wsdl.contains("HelloService"));
        assertTrue(wsdl.contains("person"));
    }

    @Test
    void sayHelloAndFindPersonShouldWorkOnPublicEndpoint() throws Exception {
        Service svc = Service.create(new URL(baseUrl + "?wsdl"), SERVICE_QNAME);
        HelloService port = svc.getPort(HelloService.class);

        assertEquals("Bonjour, ClientJava", port.sayHello("ClientJava"));
        assertEquals("Bonjour, inconnu", port.sayHello(null));

        Person person = port.findPersonById("P-777");
        assertNotNull(person);
        assertEquals("P-777", person.getId());
        assertEquals("Ada Lovelace", person.getName());
        assertEquals(36, person.getAge());
    }

    @Test
    void secureEndpointShouldRejectRequestWithoutToken() throws Exception {
        Service svc = Service.create(new URL(secureUrl + "?wsdl"), SERVICE_QNAME);
        HelloService port = svc.getPort(HelloService.class);

        assertThrows(SOAPFaultException.class, () -> port.sayHello("Anonymous"));
    }

    @Test
    void secureEndpointShouldAcceptValidUsernameToken() throws Exception {
        Service svc = Service.create(new URL(secureUrl + "?wsdl"), SERVICE_QNAME);
        HelloService port = svc.getPort(HelloService.class);

        Map<String, Object> outProps = new HashMap<>();
        outProps.put("action", "UsernameToken");
        outProps.put("user", "student");
        outProps.put("passwordType", "PasswordText");
        outProps.put("passwordCallbackRef", new UTPasswordCallback(Map.of("student", "secret123")));

        Client client = ClientProxy.getClient(port);
        client.getOutInterceptors().add(new WSS4JOutInterceptor(outProps));

        assertEquals("Bonjour, Student", port.sayHello("Student"));
        Person person = port.findPersonById("P-001");
        assertEquals("P-001", person.getId());
        assertEquals("Ada Lovelace", person.getName());
        assertEquals(36, person.getAge());
    }
}
