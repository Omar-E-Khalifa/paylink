package com.uni.paylink.mock.aquaco;

import com.uni.paylink.mock.common.Amounts;
import com.uni.paylink.mock.common.Json;
import com.uni.paylink.mock.common.MockServer;
import com.uni.paylink.mock.common.MockServer.Request;
import com.uni.paylink.mock.common.MockServer.Response;
import com.uni.paylink.mock.common.Settlement;
import java.io.StringReader;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.atomic.AtomicInteger;
import javax.xml.XMLConstants;
import javax.xml.parsers.DocumentBuilderFactory;
import org.w3c.dom.Element;
import org.w3c.dom.Node;
import org.w3c.dom.NodeList;
import org.xml.sax.InputSource;

/**
 * AquaCo (brief 2.4): SOAP-style XML over HTTP, slower (2 to 4 s), its own field names and
 * numeric result codes, and it refuses any payment above the bill amount.
 * One endpoint, POST /AquaService; the operation is the first element inside soap:Body
 * (or the root element if there is no envelope): BillInquiry, PayBill or TxnStatus.
 */
public final class AquaCoMock {

    static final Set<String> FAILURES = Set.of("101", "205", "301", "500");

    private static final Map<String, String> SEED_BILLS = Map.of(
            "5001", "210.00",
            "5002", "75.25",
            "5003", "990.00");

    private record Outcome(String txnRef, boolean paid, String aquaRef, String code) {
    }

    private final MockServer server;
    private final Map<String, BigDecimal> bills = new ConcurrentHashMap<>();
    private final Map<String, Outcome> payments = new ConcurrentHashMap<>();
    private final AtomicInteger refs = new AtomicInteger(70000);

    public AquaCoMock(int port) {
        server = new MockServer("AquaCo", port, FAILURES, false,
                () -> ThreadLocalRandom.current().nextLong(2000, 4001));
        resetData();
        server.onReset(this::resetData);
        server.route("POST", "/AquaService", this::soap)
                .route("POST", "/admin/bills", this::setBill);
    }

    public static void main(String[] args) throws Exception {
        int port = Integer.parseInt(System.getenv().getOrDefault("PORT", "9002"));
        new AquaCoMock(port).server.start();
    }

    private void resetData() {
        bills.clear();
        SEED_BILLS.forEach((account, amount) -> bills.put(account, new BigDecimal(amount)));
        payments.clear();
    }

    private Response soap(Request r) {
        Element op = operation(r.body());
        return switch (op.getLocalName()) {
            case "BillInquiry" -> inquiry(op);
            case "PayBill" -> pay(op);
            case "TxnStatus" -> status(op);
            default -> throw new IllegalArgumentException("Unknown operation " + op.getLocalName()
                    + " (expected BillInquiry, PayBill or TxnStatus)");
        };
    }

    private Response inquiry(Element op) {
        String account = text(op, "AccountNo");
        BigDecimal due = bills.get(account);
        if (due == null) {
            return result("BillInquiryResult", "101", "AccountNo", account);
        }
        return result("BillInquiryResult", "0", "AccountNo", account, "DueAmt", due.toPlainString());
    }

    private synchronized Response pay(Element op) {
        String txnRef = text(op, "TxnRef");
        String account = text(op, "AccountNo");
        BigDecimal amount = Amounts.parse(text(op, "Amt"), "Amt");
        server.countPayRequest();

        Outcome previous = payments.get(txnRef);
        if (previous != null) {
            server.log("duplicate TxnRef " + txnRef + ", returning the first result");
            return payResult(previous);
        }
        BigDecimal due = bills.get(account);
        String forced = server.mode().failWith();
        Outcome outcome;
        if (forced != null) {
            outcome = new Outcome(txnRef, false, null, forced);
        } else if (due == null) {
            outcome = new Outcome(txnRef, false, null, "101");
        } else if (due.signum() == 0) {
            outcome = new Outcome(txnRef, false, null, "301");
        } else if (amount.compareTo(due) > 0) {
            outcome = new Outcome(txnRef, false, null, "205");
        } else {
            String aquaRef = "AQ" + refs.incrementAndGet();
            bills.put(account, due.subtract(amount));
            server.settlement().add(new Settlement.Line(txnRef, aquaRef, account, amount, Instant.now()));
            outcome = new Outcome(txnRef, true, aquaRef, "0");
        }
        payments.put(txnRef, outcome);
        return payResult(outcome);
    }

    private Response status(Element op) {
        String txnRef = text(op, "TxnRef");
        Outcome o = payments.get(txnRef);
        if (o == null) {
            return result("TxnStatusResult", "404", "TxnRef", txnRef);
        }
        return o.paid()
                ? result("TxnStatusResult", "0", "TxnRef", txnRef, "TxnState", "PAID", "AquaRef", o.aquaRef())
                : result("TxnStatusResult", "0", "TxnRef", txnRef, "TxnState", "FAILED", "ErrorCode", o.code());
    }

    private Response payResult(Outcome o) {
        return o.paid()
                ? result("PayBillResult", "0", "TxnRef", o.txnRef(), "AquaRef", o.aquaRef())
                : result("PayBillResult", o.code(), "TxnRef", o.txnRef());
    }

    private Response setBill(Request r) {
        Map<String, String> f = Json.parse(r.body());
        String account = MockServer.required(f, "accountNo");
        BigDecimal amount = new BigDecimal(MockServer.required(f, "dueAmt")).setScale(2);
        bills.put(account, amount);
        return Response.json(200, Json.obj("accountNo", account, "dueAmt", amount.toPlainString()));
    }

    /** SOAP-style answer. HTTP is always 200; the outcome is in ResultCode (0 = success). */
    private static Response result(String element, String code, String... extra) {
        StringBuilder sb = new StringBuilder("<?xml version=\"1.0\" encoding=\"UTF-8\"?>")
                .append("<soap:Envelope xmlns:soap=\"http://schemas.xmlsoap.org/soap/envelope/\">")
                .append("<soap:Body><").append(element).append('>')
                .append("<ResultCode>").append(code).append("</ResultCode>")
                .append("<ResultDesc>").append(escape(describe(code))).append("</ResultDesc>");
        for (int i = 0; i < extra.length; i += 2) {
            sb.append('<').append(extra[i]).append('>').append(escape(extra[i + 1]))
                    .append("</").append(extra[i]).append('>');
        }
        sb.append("</").append(element).append("></soap:Body></soap:Envelope>");
        return Response.xml(200, sb.toString());
    }

    private static String describe(String code) {
        return switch (code) {
            case "0" -> "Success";
            case "101" -> "Invalid account number";
            case "205" -> "Amount exceeds bill amount";
            case "301" -> "Bill already paid";
            case "404" -> "Transaction not found";
            default -> "System error";
        };
    }

    private static Element operation(String body) {
        try {
            DocumentBuilderFactory f = DocumentBuilderFactory.newInstance();
            f.setNamespaceAware(true);
            f.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
            f.setAttribute(XMLConstants.ACCESS_EXTERNAL_DTD, "");
            f.setAttribute(XMLConstants.ACCESS_EXTERNAL_SCHEMA, "");
            f.setExpandEntityReferences(false);
            Element root = f.newDocumentBuilder().parse(new InputSource(new StringReader(body)))
                    .getDocumentElement();
            if (!"Envelope".equals(root.getLocalName())) {
                return root;
            }
            Element soapBody = firstElement(root, "Body");
            Element op = soapBody == null ? null : firstElement(soapBody, null);
            if (op == null) {
                throw new IllegalArgumentException("soap:Body has no operation element");
            }
            return op;
        } catch (IllegalArgumentException e) {
            throw e;
        } catch (Exception e) {
            throw new IllegalArgumentException("Body is not valid XML: " + e.getMessage());
        }
    }

    private static Element firstElement(Element parent, String localName) {
        NodeList children = parent.getChildNodes();
        for (int i = 0; i < children.getLength(); i++) {
            Node n = children.item(i);
            if (n.getNodeType() == Node.ELEMENT_NODE
                    && (localName == null || localName.equals(n.getLocalName()))) {
                return (Element) n;
            }
        }
        return null;
    }

    private static String text(Element op, String name) {
        NodeList found = op.getElementsByTagNameNS("*", name);
        String v = found.getLength() == 0 ? null : found.item(0).getTextContent();
        if (v == null || v.isBlank()) {
            throw new IllegalArgumentException("Missing element " + name);
        }
        return v.trim();
    }

    private static String escape(String s) {
        return s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
    }
}
