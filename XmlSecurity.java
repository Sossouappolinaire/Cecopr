package jadx.core.xmlgen;

import javax.xml.XMLConstants;
import javax.xml.parsers.DocumentBuilderFactory;
import javax.xml.parsers.ParserConfigurationException;
import javax.xml.parsers.SAXParserFactory;
import javax.xml.transform.TransformerFactory;

/**
 * Remplace la classe XmlSecurity de jadx-core (retirée du jar au build, voir build.gradle).
 * La version d'origine plante à l'initialisation sur Android (options XML non supportées).
 * Ici chaque option est tentée, et ignorée si le système ne la connaît pas.
 */
public class XmlSecurity {

    private XmlSecurity() {
    }

    private static void feature(DocumentBuilderFactory f, String name, boolean v) {
        try {
            f.setFeature(name, v);
        } catch (Throwable ignored) {
        }
    }

    /** Appelée par ResourceStorage.setAppPackage : renvoie le nom de package tel quel. */
    public static String verifyAppPackage(String appPackage) {
        return appPackage;
    }

    /** Nom utilisé par jadx 1.5.0 (ManifestAttributes.loadXML). */
    public static DocumentBuilderFactory getDBF() throws ParserConfigurationException {
        return getSecureDbf();
    }

    public static DocumentBuilderFactory getSecureDbf() throws ParserConfigurationException {
        DocumentBuilderFactory dbf = DocumentBuilderFactory.newInstance();
        feature(dbf, XMLConstants.FEATURE_SECURE_PROCESSING, true);
        feature(dbf, "http://apache.org/xml/features/disallow-doctype-decl", true);
        feature(dbf, "http://xml.org/sax/features/external-general-entities", false);
        feature(dbf, "http://xml.org/sax/features/external-parameter-entities", false);
        feature(dbf, "http://apache.org/xml/features/nonvalidating/load-external-dtd", false);
        try {
            dbf.setXIncludeAware(false);
        } catch (Throwable ignored) {
        }
        try {
            dbf.setExpandEntityReferences(false);
        } catch (Throwable ignored) {
        }
        return dbf;
    }

    public static SAXParserFactory getSecureSaxParserFactory() {
        SAXParserFactory f = SAXParserFactory.newInstance();
        try {
            f.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
        } catch (Throwable ignored) {
        }
        try {
            f.setFeature("http://xml.org/sax/features/external-general-entities", false);
        } catch (Throwable ignored) {
        }
        return f;
    }

    public static TransformerFactory getSecureTransformerFactory() {
        TransformerFactory f = TransformerFactory.newInstance();
        try {
            f.setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true);
        } catch (Throwable ignored) {
        }
        return f;
    }
}
