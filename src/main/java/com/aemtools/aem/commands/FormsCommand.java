package com.aemtools.aem.commands;

import com.aemtools.aem.CliFlags;
import com.aemtools.aem.api.FormsApi;
import com.aemtools.aem.api.FormsApi.FormInfo;
import com.aemtools.aem.client.AemApiClient;
import com.fasterxml.jackson.databind.ObjectMapper;
import picocli.CommandLine.Command;
import picocli.CommandLine.Option;

import java.util.List;
import java.util.concurrent.Callable;

/**
 * Command for AEM Forms: list what Forms Manager holds.
 */
@Command(name = "forms", description = "Forms operations", subcommands = {
    FormsCommand.ListCommand.class,
    FormsCommand.SubmitCommand.class
})
public class FormsCommand implements Callable<Integer> {

    static final List<FormInfo> MOCK_FORMS = List.of(
        new FormInfo("/content/dam/formsanddocuments/wknd/contact-us", "Contact Us", "adaptive-form", "none",
            "/content/forms/af/wknd/contact-us.html"),
        new FormInfo("/content/dam/formsanddocuments/wknd/loan-application", "Loan Application", "adaptive-form",
            "formdatamodel", "/content/forms/af/wknd/loan-application.html"),
        new FormInfo("/content/dam/formsanddocuments/wknd/welcome-letter", "Welcome Letter",
            "interactive-communication", "", null));

    /**
     * Shows usage information when called without subcommand.
     *
     * @return exit code 0
     */
    @Override
    public Integer call() throws Exception {
        System.out.println("Use 'forms list' for operations");
        return 0;
    }

    /**
     * Lists adaptive forms, interactive communications and form templates.
     */
    @Command(name = "list", description = "List forms (adaptive forms, interactive communications, XDP/PDF)")
    public static class ListCommand implements Callable<Integer> {
        @Option(names = {"-p", "--path"}, description = "Forms Manager folder (default: "
            + FormsApi.FORMS_ROOT + "); /content/forms/af/... is accepted", defaultValue = FormsApi.FORMS_ROOT)
        private String path;

        @Override
        public Integer call() throws Exception {
            try {
                List<FormInfo> forms = CliFlags.mockMode ? MOCK_FORMS
                    : new FormsApi(new AemApiClient()).list(path);
                if (CliFlags.jsonOutput) {
                    System.out.println(new ObjectMapper().writerWithDefaultPrettyPrinter().writeValueAsString(forms));
                    return 0;
                }
                System.out.println((CliFlags.mockMode ? "[MOCK MODE] " : "") + "Forms in " + path + ":\n");
                for (FormInfo f : forms) {
                    System.out.printf("  %-26s %s%n", f.type(), f.title());
                    System.out.println("    " + (f.renderPath() != null ? f.renderPath() : f.path()));
                }
                System.out.println("\nTotal: " + forms.size());
                return 0;
            } catch (Exception e) {
                System.err.println("Error listing forms: " + e.getMessage());
                return 1;
            }
        }
    }

    /**
     * Not supported yet: submission depends on each form's submit action and CSRF handling.
     */
    @Command(name = "submit", hidden = true, description = "Not supported yet")
    public static class SubmitCommand implements Callable<Integer> {
        @Option(names = {"-f", "--form"}, description = "Form path")
        private String formPath;

        @Option(names = {"-d", "--data"}, description = "JSON form data")
        private String data;

        @Override
        public Integer call() {
            System.err.println("forms submit is not supported yet: it depends on each form's submit action. "
                + "Submit through the rendered form, or call the form's submit endpoint directly.");
            return 1;
        }
    }
}
