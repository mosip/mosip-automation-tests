package io.mosip.testrig.dslrig.dataprovider;

import java.io.BufferedOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.time.LocalDate;
import java.time.Period;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Hashtable;
import java.util.List;
import java.util.Properties;
import java.util.Set;

import org.thymeleaf.TemplateEngine;
import org.thymeleaf.context.Context;
import org.thymeleaf.templatemode.TemplateMode;
import org.thymeleaf.templateresolver.FileTemplateResolver;
import org.xhtmlrenderer.pdf.ITextRenderer;

import com.lowagie.text.DocumentException;

import io.mosip.testrig.dslrig.dataprovider.models.*;
import io.mosip.testrig.dslrig.dataprovider.preparation.MosipMasterData;
import io.mosip.testrig.dslrig.dataprovider.variables.VariableManager;

public class DocumentProvider {

    private static TemplateEngine initTemplateEngine(String contextKey) throws IOException {

        FileTemplateResolver resolver = new FileTemplateResolver();
        resolver.setPrefix(resolveDocumentTemplatePrefix(contextKey));

        resolver.setSuffix(".html");
        resolver.setTemplateMode(TemplateMode.HTML);

        TemplateEngine engine = new TemplateEngine();
        engine.setTemplateResolver(resolver);

        return engine;
    }

    /**
     * Document templates stay under the JVM temp directory. The context value is only a
     * relative suffix (for example profile_resource/documents_data/templates) and cannot
     * retarget Thymeleaf at an arbitrary folder.
     */
    private static String resolveDocumentTemplatePrefix(String contextKey) throws IOException {
        Object configured = VariableManager.getVariableValue(contextKey, "mosip.test.persona.documentsdatapath");
        if (configured == null || configured.toString().isBlank()) {
            throw new IOException("Document template path is not configured");
        }
        String relative = configured.toString().replace('\\', '/').trim();
        while (relative.startsWith("/")) {
            relative = relative.substring(1);
        }
        if (relative.isBlank() || relative.contains("..") || relative.contains(":")) {
            throw new IOException("Invalid document template path");
        }
        Path tempRoot = Paths.get(System.getProperty("java.io.tmpdir")).toAbsolutePath().normalize();
        Path prefix = tempRoot.resolve(relative).normalize();
        if (!prefix.startsWith(tempRoot) || prefix.toString().contains("..")) {
            throw new IOException("Document template path is outside the temp directory");
        }
        String prefixText = prefix.toString();
        if (!prefixText.endsWith(File.separator)) {
            prefixText = prefixText + File.separator;
        }
        return prefixText;
    }

    private static String parseTemplate(String templateName,
                                        String photo,
                                        String name,
                                        String date,
                                        String address,
                                        TemplateEngine engine) {

        Context context = new Context();
        context.setVariable("myphoto", photo);
        context.setVariable("date", date);
        context.setVariable("name", name);
        context.setVariable("address", address);

        return engine.process(templateName, context);
    }

    private static void generatePdfFromHtml(String html, File outFile) {
        try (OutputStream outputStream =
                     new BufferedOutputStream(new FileOutputStream(outFile))) {

            ITextRenderer renderer = new ITextRenderer();
            renderer.setDocumentFromString(html);
            renderer.layout();
            renderer.createPDF(outputStream);

        } catch (Exception ex) {
            ex.printStackTrace();
        }
    }

    private static void updateVariable(String contextKey,
                                       String variable,
                                       String newPath) {

        String existing = VariableManager.getVariableValue(contextKey, variable) != null
                ? VariableManager.getVariableValue(contextKey, variable).toString()
                : "";

        String updated = existing.isEmpty()
                ? newPath
                : existing + "," + newPath;

        VariableManager.setVariableValue(contextKey, variable, updated);
    }

    private static String buildAddress(ResidentModel res) {

        StringBuilder addr = new StringBuilder();

        Hashtable<String, MosipLocationModel> locs = res.getLocation();
        Set<String> keys = locs.keySet();

        for (String k : keys) {
            MosipLocationModel loc = locs.get(k);
            addr.append(" ").append(loc.getCode());
        }

        return addr.toString();
    }

    private static LocalDate calculateLicenseDate(String dob) {

        DateTimeFormatter formatter = DateTimeFormatter.ofPattern("yyyy/MM/dd");

        LocalDate birthDate = LocalDate.parse(dob, formatter);

        int age = Period.between(birthDate, LocalDate.now()).getYears();

        return birthDate.plusYears(age + 5);
    }

    public static List<MosipIDSchema> getDocTypesFromSchema(String contextKey) {

        List<MosipIDSchema> docSchema = new ArrayList<>();

        Hashtable<Double, Properties> schema =
                MosipMasterData.requireIDSchemaLatestVersion(contextKey);

        Double schemaVersion = schema.keySet().iterator().next();

        List<MosipIDSchema> lstSchema =
                (List<MosipIDSchema>) schema.get(schemaVersion).get("schemaList");

        for (MosipIDSchema item : lstSchema) {

            if (!item.getRequired() && !item.getInputRequired())
                continue;

            if ("documentType".equals(item.getType()))
                docSchema.add(item);
        }

        return docSchema;
    }

    private static MosipDocCategoryModel getDocCategoryByType(
            String docType,
            List<MosipDocCategoryModel> docCats) {

        for (MosipDocCategoryModel m : docCats) {
            if (m.getIsActive() && m.getCode().equals(docType))
                return m;
        }

        return null;
    }

    public static List<MosipDocument> generateDocuments(
            ResidentModel res,
            String contextKey) throws Exception {

        List<String> docs = new ArrayList<>();

        TemplateEngine templateEngine = initTemplateEngine(contextKey);

        String name = res.getName().getFirstName() + " " + res.getName().getSurName();
        String photo = res.getBiometric().getEncodedPhoto();

        String address = buildAddress(res);

        LocalDate licenseDate = calculateLicenseDate(res.getDob());

        String date = licenseDate.toString();


        String passportHtml =
                parseTemplate("passport", photo, name, date, address, templateEngine);

        File passportFile = File.createTempFile("Passport_", ".pdf");

        generatePdfFromHtml(passportHtml, passportFile);

        docs.add(passportFile.getAbsolutePath());

        updateVariable(contextKey, "Passport_", passportFile.getAbsolutePath());


        String dlHtml =
                parseTemplate("driverlicense", photo, name, date, address, templateEngine);

        File dlFile = File.createTempFile("DrivingLic_", ".pdf");

        generatePdfFromHtml(dlHtml, dlFile);

        docs.add(dlFile.getAbsolutePath());

        updateVariable(contextKey, "DrivingLic_", dlFile.getAbsolutePath());


        List<MosipDocument> lstDocs = new ArrayList<>();

        List<MosipDocCategoryModel> docCats =
                MosipMasterData.getDocumentCategories(contextKey);

        List<MosipIDSchema> schemaList =
                getDocTypesFromSchema(contextKey);

        for (MosipIDSchema schema : schemaList) {

            MosipDocCategoryModel catModel =
                    getDocCategoryByType(schema.getSubType(), docCats);

            if (catModel == null)
                continue;

            List<MosipDocTypeModel> allDocTypes =
                    MosipMasterData.getMappedDocumentTypes(
                            catModel.getCode(),
                            catModel.getLangCode(),
                            contextKey);

            if (allDocTypes == null || allDocTypes.isEmpty())
                continue;

            MosipDocument doc = new MosipDocument();

            doc.setDocCategoryName(catModel.getName());
            doc.setDocCategoryCode(catModel.getCode());
            doc.setDocCategoryLang(catModel.getLangCode());

            List<MosipDocTypeModel> docTypes = new ArrayList<>();
            List<String> catDocs = new ArrayList<>();

            doc.setType(docTypes);
            doc.setDocs(catDocs);

            int i = 0;

            for (MosipDocTypeModel dt : allDocTypes) {

                docTypes.add(dt);

                catDocs.add(docs.get(i % docs.size()));

                i++;
            }

            lstDocs.add(doc);
        }

        return lstDocs;
    }

    public static List<MosipDocument> generateDocuments(
            ResidentModel res,
            String contextKey,
            boolean generateLowQualityDocuments) throws Exception {


        return generateDocuments(res, contextKey);
    }
}
