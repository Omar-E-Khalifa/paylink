package com.uni.paylink.integration.service;

import com.uni.paylink.integration.dto.FailureReason;
import java.io.IOException;
import java.io.StringReader;
import java.util.Optional;
import javax.xml.XMLConstants;
import javax.xml.parsers.DocumentBuilder;
import javax.xml.parsers.DocumentBuilderFactory;
import javax.xml.parsers.ParserConfigurationException;
import org.w3c.dom.Document;
import org.w3c.dom.NodeList;
import org.xml.sax.ErrorHandler;
import org.xml.sax.InputSource;
import org.xml.sax.SAXException;
import org.xml.sax.SAXParseException;

/**
 * AquaCo wire format: SOAP-style XML, AquaCo's element names (AccountNo, TxnRef, Amt) and its
 * numeric result codes, in one place. Parsing refuses DOCTYPEs, so a response cannot pull in
 * external entities.
 */
final class AquaCoMessages {

    /** Field name the catalog defines for AquaCo (biller_fields); AquaCo calls it AccountNo. */
    static final String ACCOUNT_NUMBER = "accountNumber";

    static final String SUCCESS = "0";
    static final String TXN_NOT_FOUND = "404";

    private static final String ENVELOPE_START = "<?xml version=\"1.0\" encoding=\"UTF-8\"?>"
            + "<soap:Envelope xmlns:soap=\"http://schemas.xmlsoap.org/soap/envelope/\"><soap:Body>";
    private static final String ENVELOPE_END = "</soap:Body></soap:Envelope>";

    private static final ErrorHandler SILENT = new ErrorHandler() {
        @Override
        public void warning(SAXParseException e) {
            // ignored: warnings do not make the answer unreadable
        }

        @Override
        public void error(SAXParseException e) throws SAXException {
            throw e;
        }

        @Override
        public void fatalError(SAXParseException e) throws SAXException {
            throw e;
        }
    };

    private AquaCoMessages() {
    }

    static String billInquiry(String accountNo) {
        return envelope("<BillInquiry>" + element("AccountNo", accountNo) + "</BillInquiry>");
    }

    static String payBill(String txnRef, String accountNo, String amount) {
        return envelope("<PayBill>" + element("TxnRef", txnRef) + element("AccountNo", accountNo)
                + element("Amt", amount) + "</PayBill>");
    }

    static String txnStatus(String txnRef) {
        return envelope("<TxnStatus>" + element("TxnRef", txnRef) + "</TxnStatus>");
    }

    /** A parsed AquaCo answer; read values by element name, wherever they sit in the body. */
    static final class Answer {
        private final Document document;

        private Answer(Document document) {
            this.document = document;
        }

        Optional<String> value(String elementName) {
            NodeList found = document.getElementsByTagNameNS("*", elementName);
            if (found.getLength() == 0) {
                return Optional.empty();
            }
            String text = found.item(0).getTextContent();
            return text == null || text.isBlank() ? Optional.empty() : Optional.of(text.trim());
        }

        String resultCode() {
            return value("ResultCode").orElseThrow(() -> new IllegalArgumentException("No ResultCode"));
        }
    }

    /**
     * @throws IllegalArgumentException if the body is not readable XML or has no ResultCode
     */
    static Answer parse(String body) {
        try {
            DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
            factory.setNamespaceAware(true);
            factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
            factory.setAttribute(XMLConstants.ACCESS_EXTERNAL_DTD, "");
            factory.setAttribute(XMLConstants.ACCESS_EXTERNAL_SCHEMA, "");
            factory.setExpandEntityReferences(false);
            DocumentBuilder builder = factory.newDocumentBuilder();
            builder.setErrorHandler(SILENT);
            Answer answer = new Answer(builder.parse(new InputSource(new StringReader(body))));
            answer.resultCode();
            return answer;
        } catch (ParserConfigurationException | SAXException | IOException e) {
            throw new IllegalArgumentException("Unreadable AquaCo answer", e);
        }
    }

    static FailureReason reason(String resultCode) {
        if (resultCode == null) {
            return FailureReason.UNKNOWN_ERROR;
        }
        return switch (resultCode) {
            case "101" -> FailureReason.INVALID_ACCOUNT;
            case "205" -> FailureReason.AMOUNT_EXCEEDS_BILL;
            case "301" -> FailureReason.BILL_ALREADY_PAID;
            case "500" -> FailureReason.BILLER_UNAVAILABLE;
            default -> FailureReason.UNKNOWN_ERROR;
        };
    }

    private static String envelope(String operation) {
        return ENVELOPE_START + operation + ENVELOPE_END;
    }

    private static String element(String name, String value) {
        return "<" + name + ">" + escape(value == null ? "" : value) + "</" + name + ">";
    }

    private static String escape(String value) {
        return value.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
                .replace("\"", "&quot;").replace("'", "&apos;");
    }
}
