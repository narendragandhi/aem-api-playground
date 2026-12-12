package com.aemtools.aem.commands;

import com.aemtools.aem.CliFlags;
import com.aemtools.aem.api.ModelsApi;
import com.aemtools.aem.api.ModelsApi.Field;
import com.aemtools.aem.api.ModelsApi.Model;
import com.aemtools.aem.client.AemApiClient;
import com.fasterxml.jackson.databind.ObjectMapper;
import picocli.CommandLine.Command;
import picocli.CommandLine.Option;

import java.util.List;
import java.util.concurrent.Callable;

/**
 * Command for Content Fragment Models: list them and show a model's fields.
 */
@Command(name = "models", description = "Content Fragment Models operations", subcommands = {
    ModelsCommand.ListCommand.class,
    ModelsCommand.GetCommand.class,
    ModelsCommand.CreateCommand.class
})
public class ModelsCommand implements Callable<Integer> {

    private static AemApiClient sharedClient;

    public static void setSharedClient(AemApiClient client) {
        sharedClient = client;
    }

    private static ModelsApi getApi() {
        if (sharedClient == null) {
            sharedClient = new AemApiClient();
        }
        return new ModelsApi(sharedClient);
    }

    static final List<Model> MOCK_MODELS = List.of(
        new Model("/conf/wknd-shared/settings/dam/cfm/models/adventure", "adventure", "Adventure",
            "Adventure trip details", "enabled", List.of(
                new Field("title", "Title", "text-single", "string", true),
                new Field("price", "Price", "number", "long", false),
                new Field("primaryImage", "Primary Image", "reference", "string/reference", false))),
        new Model("/conf/wknd-shared/settings/dam/cfm/models/article", "article", "Article",
            "Travel Article", "enabled", List.of(
                new Field("title", "Title", "text-single", "string", false),
                new Field("slug", "Slug", "text-single", "string", true),
                new Field("authorFragment", "Author", "fragment-reference", "string/content-fragment", false))));

    @Override
    public Integer call() throws Exception {
        System.out.println("Use 'models list' or 'models get' for operations");
        return 0;
    }

    static String json(Object value) throws Exception {
        return new ObjectMapper().writerWithDefaultPrettyPrinter().writeValueAsString(value);
    }

    /**
     * Lists Content Fragment Models.
     */
    @Command(name = "list", description = "List Content Fragment Models")
    public static class ListCommand implements Callable<Integer> {
        @Option(names = {"-p", "--path"}, description = "Configuration root to search (default: /conf)",
            defaultValue = "/conf")
        private String path;

        @Override
        public Integer call() throws Exception {
            try {
                List<Model> models = CliFlags.mockMode
                    ? MOCK_MODELS.stream().filter(m -> m.path().startsWith(path)).toList()
                    : getApi().list(path);
                if (CliFlags.jsonOutput) {
                    System.out.println(json(models));
                    return 0;
                }
                System.out.println((CliFlags.mockMode ? "[MOCK MODE] " : "")
                    + "Content Fragment Models in " + path + ":\n");
                for (Model m : models) {
                    System.out.println("  " + m.name() + " - " + m.title()
                        + ("enabled".equals(m.status()) ? "" : " [" + m.status() + "]"));
                    System.out.println("    " + m.path());
                }
                System.out.println("\nTotal: " + models.size());
                return 0;
            } catch (Exception e) {
                System.err.println("Error listing models: " + e.getMessage());
                return 1;
            }
        }
    }

    /**
     * Shows a Content Fragment Model and its fields.
     */
    @Command(name = "get", description = "Show a Content Fragment Model and its fields")
    public static class GetCommand implements Callable<Integer> {
        @Option(names = {"-n", "--name"}, description = "Model name or full model path", required = true)
        private String name;

        @Option(names = {"-p", "--path"}, description = "Configuration root to look the name up in (default: /conf)",
            defaultValue = "/conf")
        private String configPath;

        @Override
        public Integer call() throws Exception {
            try {
                Model model;
                if (CliFlags.mockMode) {
                    model = MOCK_MODELS.stream()
                        .filter(m -> m.name().equals(name) || m.path().equals(name)).findFirst()
                        .orElseThrow(() -> new IllegalArgumentException("No mock model named " + name));
                } else {
                    model = getApi().get(name, configPath);
                }
                if (CliFlags.jsonOutput) {
                    System.out.println(json(model));
                    return 0;
                }
                System.out.println((CliFlags.mockMode ? "[MOCK MODE] " : "") + model.title()
                    + " (" + model.name() + ", " + model.status() + ")");
                System.out.println("  " + model.path());
                if (!model.description().isEmpty()) {
                    System.out.println("  " + model.description());
                }
                System.out.println("\n  Fields:");
                for (Field f : model.fields()) {
                    System.out.printf("    %-24s %-22s %s%s%n", f.name(), f.type(), f.label(),
                        f.required() ? "  (required)" : "");
                }
                return 0;
            } catch (Exception e) {
                System.err.println("Error reading model: " + e.getMessage());
                return 1;
            }
        }
    }

    /**
     * Not supported yet: creating a model needs the full form-builder node structure.
     */
    @Command(name = "create", hidden = true, description = "Not supported yet")
    public static class CreateCommand implements Callable<Integer> {
        @Option(names = {"-n", "--name"}, description = "Model name")
        private String name;

        @Option(names = {"-p", "--path"}, description = "Configuration path")
        private String configPath;

        @Option(names = {"-t", "--title"}, description = "Model title")
        private String title;

        @Override
        public Integer call() {
            System.err.println("models create is not supported yet. Create the model in Tools > Assets > "
                + "Content Fragment Models, or deploy it in a content package.");
            return 1;
        }
    }
}
