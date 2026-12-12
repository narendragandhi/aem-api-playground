package com.aemtools.aem.commands;

import com.aemtools.aem.CliFlags;
import com.aemtools.aem.api.GuidesApi;
import com.aemtools.aem.client.AemApiClient;
import com.fasterxml.jackson.databind.JsonNode;
import picocli.CommandLine;
import picocli.CommandLine.Command;
import picocli.CommandLine.Option;
import picocli.CommandLine.Spec;

import java.io.IOException;
import java.util.List;

@Command(name = "guides", mixinStandardHelpOptions = true, description = "Work with AEM Guides DITA maps")
public class GuidesCommand implements Runnable {
    @Spec
    private CommandLine.Model.CommandSpec spec;

    @Override
    public void run() {
        spec.commandLine().usage(spec.commandLine().getOut());
    }

    @Command(name = "presets", mixinStandardHelpOptions = true, description = "List output presets for a DITA map")
    public int presets(@Option(names = "--map", required = true) String map) {
        return execute("list presets for " + map, api -> api.outputPresets(map));
    }

    @Command(name = "generate", mixinStandardHelpOptions = true, description = "Start Guides output generation")
    public int generate(@Option(names = "--map", required = true) String map,
        @Option(names = "--preset-id", required = true) String presetId,
        @Option(names = "--apply", description = "Start generation on the configured author") boolean apply) {
        if (!apply) {
            spec.commandLine().getOut().println("Preview: generate " + presetId + " for " + map + " (use --apply)");
            return 0;
        }
        return execute("start output generation", api -> api.generateOutput(map, presetId));
    }

    @Command(name = "output-status", mixinStandardHelpOptions = true, description = "Read generation status")
    public int outputStatus(@Option(names = "--map", required = true) String map,
        @Option(names = "--generation-id", required = true) String id) {
        return execute("read generation status", api -> api.outputStatus(map, id));
    }

    @Command(name = "translate", mixinStandardHelpOptions = true, description = "Create a Guides translation project")
    public int translate(@Option(names = "--map", required = true) String map,
        @Option(names = "--title", required = true) String title,
        @Option(names = "--language", required = true, description = "Target language; repeat for more")
        List<String> languages,
        @Option(names = "--apply", description = "Create the project on the configured author") boolean apply) {
        if (!apply) {
            spec.commandLine().getOut().println("Preview: create a Guides project for " + map
                + " in " + languages + " (use --apply)");
            return 0;
        }
        return execute("create a translation project", api -> api.createTranslation(map, title, languages));
    }

    @Command(name = "translation-status", mixinStandardHelpOptions = true,
        description = "Read translation project creation status")
    public int translationStatus(@Option(names = "--project", required = true) String projectPath) {
        return execute("read translation project creation status", api -> api.translationStatus(projectPath));
    }

    private int execute(String operation, GuidesRequest request) {
        if (CliFlags.dryRunMode || CliFlags.mockMode) {
            spec.commandLine().getOut().println("Would " + operation);
            return 0;
        }
        try (AemApiClient client = new AemApiClient()) {
            spec.commandLine().getOut().println(request.run(new GuidesApi(client)).toPrettyString());
            return 0;
        } catch (Exception e) {
            spec.commandLine().getErr().println("Could not " + operation + ": " + e.getMessage());
            return 1;
        }
    }

    @FunctionalInterface
    private interface GuidesRequest {
        JsonNode run(GuidesApi api) throws IOException;
    }
}
