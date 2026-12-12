package com.aemtools.aem.commands;

import com.aemtools.aem.CliFlags;
import com.aemtools.aem.api.SitesApi;
import com.aemtools.aem.api.SitesApi.PageInfo;
import com.aemtools.aem.client.AemApiClient;
import com.fasterxml.jackson.databind.ObjectMapper;
import picocli.CommandLine.Command;
import picocli.CommandLine.Option;

import java.util.List;
import java.util.concurrent.Callable;

/**
 * Command for AEM Sites operations: list site roots and browse their page trees.
 * Read-only; uses the Sling default JSON renderer, so it works on 6.x, AMS and Cloud Service.
 */
@Command(name = "sites", description = "Sites operations", subcommands = {
    SitesCommand.ListCommand.class,
    SitesCommand.PagesCommand.class
})
public class SitesCommand implements Callable<Integer> {

    private static AemApiClient sharedClient;

    public static void setSharedClient(AemApiClient client) {
        sharedClient = client;
    }

    private static SitesApi getApi() {
        if (sharedClient == null) {
            sharedClient = new AemApiClient();
        }
        return new SitesApi(sharedClient);
    }

    static final List<PageInfo> MOCK_SITES = List.of(
        new PageInfo("/content/wknd", "WKND Adventures and Travel", 1),
        new PageInfo("/content/we-retail", "We.Retail", 1));

    static final List<PageInfo> MOCK_PAGES = List.of(
        new PageInfo("/content/wknd/us", "United States", 1),
        new PageInfo("/content/wknd/us/en", "English", 2),
        new PageInfo("/content/wknd/us/en/adventures", "Adventures", 3),
        new PageInfo("/content/wknd/us/en/magazine", "Magazine", 3),
        new PageInfo("/content/wknd/us/en/about-us", "About Us", 3));

    /**
     * Shows usage information when called without subcommand.
     *
     * @return exit code 0
     */
    @Override
    public Integer call() throws Exception {
        System.out.println("Use 'sites list' or 'sites pages' for operations");
        return 0;
    }

    static void print(String heading, List<PageInfo> pages) throws Exception {
        if (CliFlags.jsonOutput) {
            System.out.println(new ObjectMapper().writerWithDefaultPrettyPrinter().writeValueAsString(pages));
            return;
        }
        System.out.println(heading + "\n");
        for (PageInfo page : pages) {
            String indent = "  ".repeat(page.level());
            String title = page.title().isEmpty() ? "" : "  - " + page.title();
            System.out.println(indent + page.path() + title);
        }
        System.out.println("\nTotal: " + pages.size());
    }

    /**
     * Lists available sites.
     */
    @Command(name = "list", description = "List sites (cq:Page children of /content)")
    public static class ListCommand implements Callable<Integer> {

        /**
         * Executes the list sites command.
         *
         * @return exit code 0 on success, 1 on failure
         * @throws Exception if printing fails
         */
        @Override
        public Integer call() throws Exception {
            if (CliFlags.mockMode) {
                print("[MOCK MODE] Sites in /content:", MOCK_SITES);
                return 0;
            }
            try {
                print("Sites in /content:", getApi().listSites());
                return 0;
            } catch (Exception e) {
                System.err.println("Error listing sites: " + e.getMessage());
                return 1;
            }
        }
    }

    /**
     * Lists pages in a site.
     */
    @Command(name = "pages", description = "List pages in a site")
    public static class PagesCommand implements Callable<Integer> {
        @Option(names = {"-p", "--path"}, description = "Site path", defaultValue = "/content")
        private String path;

        @Option(names = {"-d", "--depth"}, description = "Page levels below the path (default: 3)",
            defaultValue = "3")
        private int depth;

        /**
         * Executes the list pages command.
         *
         * @return exit code 0 on success, 1 on failure
         * @throws Exception if printing fails
         */
        @Override
        public Integer call() throws Exception {
            if (CliFlags.mockMode) {
                List<PageInfo> pages = MOCK_PAGES.stream()
                    .filter(p -> p.path().startsWith(path.endsWith("/") ? path : path + "/"))
                    .filter(p -> p.level() <= depth)
                    .toList();
                print("[MOCK MODE] Pages in " + path + ":", pages);
                return 0;
            }
            try {
                print("Pages in " + path + ":", getApi().listPages(path, depth));
                return 0;
            } catch (Exception e) {
                System.err.println("Error listing pages: " + e.getMessage());
                return 1;
            }
        }
    }
}
