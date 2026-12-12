package com.aemtools.aem.mcp;

import com.aemtools.aem.api.AssetsApi;
import com.aemtools.aem.api.ContentFragmentApi;
import com.aemtools.aem.api.GraphQLApi;
import com.aemtools.aem.api.JcrApi;
import com.aemtools.aem.api.PagesApi;
import com.aemtools.aem.api.PackagesApi;
import com.aemtools.aem.api.QueryApi;
import com.aemtools.aem.api.ReplicationApi;
import com.aemtools.aem.api.TagsApi;
import com.aemtools.aem.api.UsersApi;
import com.aemtools.aem.api.WorkflowApi;
import com.aemtools.aem.client.AemApiClient;
import com.aemtools.aem.commands.OakCommand;
import com.aemtools.aem.commands.OakUpgradeCommand;
import com.aemtools.aem.config.ConfigManager;
import com.aemtools.aem.oak.OakJarResolver;
import com.aemtools.aem.oak.OakOfflineGuard;
import com.aemtools.aem.oak.OakToolRunner;
import com.aemtools.aem.oak.OakVersionDetector;
import com.aemtools.aem.recipes.RecipeEngine;
import com.aemtools.aem.recipes.RecipeEngine.RecipeResult;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.io.PrintWriter;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * MCP Server for Adobe Experience Manager (AEM) operations.
 * Implements the Model Context Protocol over stdio (JSON-RPC 2.0).
 * Provides Claude Code with direct access to AEM APIs.
 */
public class AemMcpServer {

  private static final String MCP_VERSION = "2024-11-05";
  private static final String SERVER_NAME = "aem-mcp-server";
  private static final String SERVER_VERSION = "1.0.0";

  private final ObjectMapper mapper = new ObjectMapper();
  private final PrintWriter out;
  private final BufferedReader in;

  private AemApiClient client;
  private WorkflowApi workflowApi;
  private AssetsApi assetsApi;
  private ContentFragmentApi contentFragmentApi;
  private TagsApi tagsApi;
  private UsersApi usersApi;
  private ReplicationApi replicationApi;
  private GraphQLApi graphqlApi;
  private PagesApi pagesApi;
  private PackagesApi packagesApi;
  private QueryApi queryApi;
  private JcrApi jcrApi;

  public AemMcpServer() {
    this(new InputStreamReader(System.in), new PrintWriter(System.out, true));
  }

  AemMcpServer(java.io.Reader reader, PrintWriter writer) {
    this.in = new BufferedReader(reader);
    this.out = writer;
  }

  public static void main(String[] args) {
    AemMcpServer server = new AemMcpServer();
    server.run();
  }

  private void initializeApis() {
    if (client == null) {
      client = new AemApiClient();
      workflowApi = new WorkflowApi(client);
      assetsApi = new AssetsApi(client);
      contentFragmentApi = new ContentFragmentApi(client);
      tagsApi = new TagsApi(client);
      usersApi = new UsersApi(client);
      replicationApi = new ReplicationApi(client);
      graphqlApi = new GraphQLApi(client);
      pagesApi = new PagesApi(client);
      packagesApi = new PackagesApi(client);
      queryApi = new QueryApi(client);
      jcrApi = new JcrApi(client);
    }
  }

  public void run() {
    try {
      String line;
      while ((line = in.readLine()) != null) {
        if (line.trim().isEmpty()) {
          continue;
        }
        try {
          JsonNode request = mapper.readTree(line);
          JsonNode response = handleRequest(request);
          if (response != null) {
            out.println(mapper.writeValueAsString(response));
          }
        } catch (Exception e) {
          ObjectNode error = createErrorResponse(null, -32700, "Parse error: " + e.getMessage());
          out.println(mapper.writeValueAsString(error));
        }
      }
    } catch (Exception e) {
      System.err.println("Server error: " + e.getMessage());
    }
  }

  private JsonNode handleRequest(JsonNode request) {
    String method = request.path("method").asText();
    JsonNode params = request.get("params");
    JsonNode id = request.get("id");

    // JSON-RPC notifications (no id, e.g. notifications/initialized) must never get a response.
    if (id == null || id.isNull()) {
      return null;
    }

    try {
      Object result = switch (method) {
        case "initialize" -> handleInitialize(params);
        case "tools/list" -> handleToolsList();
        case "tools/call" -> handleToolsCall(params);
        case "ping" -> Map.of();
        default -> throw new MethodNotFoundException(method);
      };

      return createSuccessResponse(id, result);
    } catch (MethodNotFoundException e) {
      return createErrorResponse(id, -32601, e.getMessage());
    } catch (Exception e) {
      return createErrorResponse(id, -32603, e.getMessage());
    }
  }

  private static final class MethodNotFoundException extends Exception {
    MethodNotFoundException(String method) {
      super("Method not found: " + method);
    }
  }

  private Object handleInitialize(JsonNode params) {
    return Map.of(
        "protocolVersion", MCP_VERSION,
        "capabilities", Map.of(
            "tools", Map.of()
        ),
        "serverInfo", Map.of(
            "name", SERVER_NAME,
            "version", SERVER_VERSION
        )
    );
  }

  private Object handleToolsList() {
    ArrayNode tools = mapper.createArrayNode();

    // Connection tools
    tools.add(buildTool("aem_connect", "Connect to an AEM environment",
        Map.of(
            "environment", prop("string", "Environment name (dev, staging, prod)", true),
            "url", prop("string", "AEM server URL (optional)", false),
            "username", prop("string", "Username (optional)", false),
            "password", prop("string", "Password (optional)", false)
        )));

    tools.add(buildTool("aem_status", "Get current connection status",
        Map.of()));

    // Workflow tools
    tools.add(buildTool("aem_workflow_list", "List workflow instances",
        Map.of(
            "status", prop("string", "Filter: RUNNING, COMPLETED, ABORTED, SUSPENDED", false),
            "limit", prop("integer", "Max results (default 50)", false)
        )));

    tools.add(buildTool("aem_workflow_start", "Start a new workflow",
        Map.of(
            "model", prop("string", "Workflow model path", true),
            "payload", prop("string", "Content path to process", true)
        )));

    tools.add(buildTool("aem_workflow_terminate", "Terminate a workflow",
        Map.of("instanceId", prop("string", "Workflow instance ID", true))));

    tools.add(buildTool("aem_workflow_models", "List workflow models", Map.of()));

    tools.add(buildTool("aem_workflow_stats", "Get workflow statistics", Map.of()));

    // Asset tools
    tools.add(buildTool("aem_assets_list", "List assets in a folder",
        Map.of(
            "path", prop("string", "DAM folder path", true),
            "limit", prop("integer", "Max results (default 50)", false)
        )));

    tools.add(buildTool("aem_assets_get", "Get asset details",
        Map.of("path", prop("string", "Asset path", true))));

    tools.add(buildTool("aem_assets_delete", "Delete an asset",
        Map.of("path", prop("string", "Asset path", true))));

    tools.add(buildTool("aem_assets_move", "Move an asset",
        Map.of(
            "source", prop("string", "Source path", true),
            "destination", prop("string", "Destination path", true)
        )));

    tools.add(buildTool("aem_assets_search", "Search for assets",
        Map.of(
            "query", prop("string", "Search query", true),
            "limit", prop("integer", "Max results (default 20)", false)
        )));

    tools.add(buildTool("aem_folder_create", "Create a DAM folder",
        Map.of(
            "parentPath", prop("string", "Parent folder path", true),
            "name", prop("string", "Folder name", true),
            "title", prop("string", "Display title (optional)", false)
        )));

    // Content Fragment tools
    tools.add(buildTool("aem_cf_list", "List content fragments",
        Map.of(
            "path", prop("string", "Folder path", true),
            "limit", prop("integer", "Max results (default 50)", false)
        )));

    tools.add(buildTool("aem_cf_get", "Get content fragment details",
        Map.of("path", prop("string", "Fragment path", true))));

    tools.add(buildTool("aem_cf_create", "Create a content fragment",
        Map.of(
            "parentPath", prop("string", "Parent folder", true),
            "name", prop("string", "Fragment name", true),
            "model", prop("string", "Model path", true),
            "title", prop("string", "Display title (optional)", false)
        )));

    tools.add(buildTool("aem_cf_delete", "Delete a content fragment",
        Map.of("path", prop("string", "Fragment path", true))));

    tools.add(buildTool("aem_cf_export", "Export fragments to JSON",
        Map.of(
            "path", prop("string", "Folder path", true),
            "limit", prop("integer", "Max fragments (default 100)", false)
        )));

    // Tag tools
    tools.add(buildTool("aem_tags_list", "List tags",
        Map.of(
            "path", prop("string", "Tag path (default /content/cq:tags)", false),
            "recursive", prop("boolean", "Include nested tags", false),
            "limit", prop("integer", "Max results (default 100)", false)
        )));

    tools.add(buildTool("aem_tags_namespaces", "List tag namespaces", Map.of()));

    tools.add(buildTool("aem_tags_create", "Create a tag",
        Map.of(
            "tagId", prop("string", "Tag ID (namespace:tag)", true),
            "title", prop("string", "Display title", true),
            "description", prop("string", "Description (optional)", false)
        )));

    tools.add(buildTool("aem_tags_delete", "Delete a tag",
        Map.of(
            "tagId", prop("string", "Tag ID", true),
            "force", prop("boolean", "Force delete if in use", false)
        )));

    tools.add(buildTool("aem_tags_apply", "Apply tags to content",
        Map.of(
            "contentPath", prop("string", "Content path", true),
            "tags", prop("array", "Tag IDs to apply", true),
            "replace", prop("boolean", "Replace existing (default false)", false)
        )));

    tools.add(buildTool("aem_tags_usage", "Get tag usage count",
        Map.of("tagId", prop("string", "Tag ID", true))));

    // User tools
    tools.add(buildTool("aem_users_list", "List users",
        Map.of(
            "path", prop("string", "Users path (default /home/users)", false),
            "limit", prop("integer", "Max results (default 50)", false)
        )));

    tools.add(buildTool("aem_users_get", "Get user details with groups",
        Map.of("userId", prop("string", "User ID", true))));

    tools.add(buildTool("aem_users_create", "Create a user",
        Map.of(
            "userId", prop("string", "User ID", true),
            "password", prop("string", "Password", true),
            "email", prop("string", "Email (optional)", false),
            "givenName", prop("string", "First name (optional)", false),
            "familyName", prop("string", "Last name (optional)", false)
        )));

    tools.add(buildTool("aem_users_delete", "Delete a user",
        Map.of("userId", prop("string", "User ID", true))));

    tools.add(buildTool("aem_groups_list", "List groups",
        Map.of("limit", prop("integer", "Max results (default 50)", false))));

    tools.add(buildTool("aem_groups_members", "Get group members",
        Map.of("groupId", prop("string", "Group ID", true))));

    tools.add(buildTool("aem_users_add_to_group", "Add user to group",
        Map.of(
            "userId", prop("string", "User ID", true),
            "groupId", prop("string", "Group ID", true)
        )));

    // Replication tools
    tools.add(buildTool("aem_replicate_activate", "Publish content",
        Map.of("path", prop("string", "Content path", true))));

    tools.add(buildTool("aem_replicate_deactivate", "Unpublish content",
        Map.of("path", prop("string", "Content path", true))));

    tools.add(buildTool("aem_replicate_status", "Get publish status",
        Map.of("path", prop("string", "Content path", true))));

    // GraphQL tools
    tools.add(buildTool("aem_graphql_execute", "Execute GraphQL query",
        Map.of(
            "query", prop("string", "GraphQL query", true),
            "variables", prop("object", "Variables (optional)", false)
        )));

    tools.add(buildTool("aem_graphql_persisted", "Execute persisted query",
        Map.of(
            "endpoint", prop("string", "Persisted query endpoint", true),
            "variables", prop("object", "Variables (optional)", false)
        )));

    // Page tools
    tools.add(buildTool("aem_pages_list", "List pages",
        Map.of(
            "path", prop("string", "Parent page path", true),
            "limit", prop("integer", "Max results (default 50)", false)
        )));

    tools.add(buildTool("aem_pages_get", "Get page details",
        Map.of("path", prop("string", "Page path", true))));

    tools.add(buildTool("aem_pages_create", "Create a page",
        Map.of(
            "parentPath", prop("string", "Parent path", true),
            "name", prop("string", "Page name", true),
            "title", prop("string", "Page title", true),
            "template", prop("string", "Template path", true)
        )));

    tools.add(buildTool("aem_pages_delete", "Delete a page",
        Map.of("path", prop("string", "Page path", true))));

    // Package tools
    tools.add(buildTool("aem_packages_list", "List packages",
        Map.of("group", prop("string", "Package group (optional)", false))));

    tools.add(buildTool("aem_packages_build", "Build a package",
        Map.of(
            "group", prop("string", "Package group", true),
            "name", prop("string", "Package name", true)
        )));

    tools.add(buildTool("aem_packages_install", "Install a package",
        Map.of(
            "group", prop("string", "Package group", true),
            "name", prop("string", "Package name", true)
        )));

    tools.add(buildTool("aem_packages_get", "Get package details",
        Map.of(
            "group", prop("string", "Package group", true),
            "name", prop("string", "Package name", true)
        )));

    tools.add(buildTool("aem_packages_uninstall", "Uninstall a package",
        Map.of(
            "group", prop("string", "Package group", true),
            "name", prop("string", "Package name", true)
        )));

    tools.add(buildTool("aem_packages_delete", "Delete a package",
        Map.of(
            "group", prop("string", "Package group", true),
            "name", prop("string", "Package name", true)
        )));

    tools.add(buildTool("aem_packages_upload", "Upload a local .zip package",
        Map.of("path", prop("string", "Absolute path to the local .zip file", true))));

    tools.add(buildTool("aem_packages_download", "Download a package to a local file",
        Map.of(
            "group", prop("string", "Package group", true),
            "name", prop("string", "Package name", true),
            "destination", prop("string", "Output directory (default current dir)", false),
            "fileName", prop("string", "Output file name (default <name>.zip)", false)
        )));

    // Recipe tools - multi-step automation runbooks not covered by Adobe's hosted MCP
    tools.add(buildTool("aem_recipe_site_launch", "Launch a new site: create pages and publish",
        Map.of(
            "sitePath", prop("string", "Site root path (e.g. /content/mysite)", true),
            "title", prop("string", "Site title (optional)", false),
            "template", prop("string", "Page template path (optional)", false),
            "publish", prop("boolean", "Publish after creation (default true)", false)
        )));

    tools.add(buildTool("aem_recipe_content_backup", "Backup a content path to a downloaded package",
        Map.of(
            "path", prop("string", "Content path to backup", true),
            "outputDir", prop("string", "Local output directory (default ./backup)", false),
            "group", prop("string", "Package group (default backups)", false)
        )));

    tools.add(buildTool("aem_recipe_asset_batch", "Batch upload, tag, and publish local assets",
        Map.of(
            "localPath", prop("string", "Local folder containing assets", true),
            "destPath", prop("string", "AEM DAM destination path", true),
            "tags", prop("string", "Comma-separated tags (optional)", false),
            "publish", prop("boolean", "Publish after processing (default true)", false)
        )));

    tools.add(buildTool("aem_recipe_user_onboard", "Onboard a user: create and add to groups",
        Map.of(
            "userId", prop("string", "User ID", true),
            "password", prop("string", "User password", true),
            "email", prop("string", "User email (optional)", false),
            "groups", prop("string", "Comma-separated groups (default contributors)", false)
        )));

    tools.add(buildTool("aem_recipe_package_migrate", "Migrate a package to another AEM environment",
        Map.of(
            "name", prop("string", "Package name", true),
            "group", prop("string", "Package group (default my_packages)", false),
            "targetUrl", prop("string", "Target AEM URL", true),
            "targetAuth", prop("string", "Target Basic Auth (base64 user:pass)", false),
            "targetToken", prop("string", "Target Bearer access token", false),
            "install", prop("boolean", "Install after upload (default true)", false)
        )));

    // Oak maintenance tools (oak-run / oak-upgrade; offline segment-store operations)
    tools.add(buildTool("aem_oak_detect", "Detect the Oak version of the connected AEM instance to pick the matching oak-run jar",
        Map.of()));

    tools.add(buildTool("aem_oak_check", "Run oak-run consistency check on a segment store (offline; AEM must be stopped)",
        Map.of(
            "jar", prop("string", "Path to the oak-run jar (optional if AEM_API_OAK_RUN or a saved default is set)", false),
            "store", prop("string", "Path to the segment store", true),
            "fdsPath", prop("string", "Path to the FileDataStore", false),
            "heap", prop("string", "JVM max heap, e.g. 4g", false),
            "force", prop("boolean", "Run even if a local AEM instance appears to be running", false)
        )));

    tools.add(buildTool("aem_oak_compact", "Run oak-run compaction on a TarMK segment store (offline; AEM must be stopped)",
        Map.of(
            "jar", prop("string", "Path to the oak-run jar", false),
            "store", prop("string", "Path to the segment store", true),
            "fdsPath", prop("string", "Path to the FileDataStore", false),
            "heap", prop("string", "JVM max heap, e.g. 4g", false),
            "force", prop("boolean", "Run even if a local AEM instance appears to be running", false)
        )));

    tools.add(buildTool("aem_oak_reindex", "Reindex a Lucene index via oak-run index --reindex (offline; AEM must be stopped)",
        Map.of(
            "jar", prop("string", "Path to the oak-run jar", false),
            "store", prop("string", "Path to the segment store", true),
            "indexPaths", prop("string", "Comma-separated index paths, e.g. /oak:index/cqPageLucene", true),
            "fdsPath", prop("string", "Path to the FileDataStore", false),
            "heap", prop("string", "JVM max heap, e.g. 4g", false),
            "force", prop("boolean", "Run even if a local AEM instance appears to be running", false)
        )));

    tools.add(buildTool("aem_oak_backup", "Back up a segment store via oak-run backup (offline; AEM must be stopped)",
        Map.of(
            "jar", prop("string", "Path to the oak-run jar", false),
            "store", prop("string", "Path to the segment store", true),
            "target", prop("string", "Backup target directory or file", true),
            "heap", prop("string", "JVM max heap, e.g. 4g", false),
            "force", prop("boolean", "Run even if a local AEM instance appears to be running", false)
        )));

    tools.add(buildTool("aem_oak_upgrade", "Migrate content between offline Oak repositories via oak-upgrade",
        Map.of(
            "jar", prop("string", "Path to the oak-upgrade jar", false),
            "source", prop("string", "Source segment store path or mongodb:// URI", true),
            "target", prop("string", "Target segment store path or mongodb:// URI", true),
            "include", prop("string", "Comma-separated paths to include", false),
            "exclude", prop("string", "Comma-separated paths to exclude", false),
            "heap", prop("string", "JVM max heap, e.g. 8g", false),
            "force", prop("boolean", "Run even if a local AEM instance appears to be running", false)
        )));

    tools.add(buildTool("aem_query", "Run a Query Builder search (content search via /bin/querybuilder.json)",
        Map.of(
            "path", prop("string", "Content path to search under (default /content)", false),
            "type", prop("string", "Primary node type filter, e.g. cq:Page or dam:Asset", false),
            "params", prop("string", "Comma-separated extra Query Builder key=value parameters, e.g. property=cq:tags,property.value=geo:us", false),
            "limit", prop("integer", "Max hits (0 = unbounded)", false)
        )));

    tools.add(buildTool("aem_jcr_get", "Read a JCR node as JSON (node renderer with depth)",
        Map.of(
            "path", prop("string", "Node path", true),
            "depth", prop("integer", "Recursion depth (-1 = all levels, default 1)", false)
        )));

    tools.add(buildTool("aem_jcr_save", "Save properties on a JCR node via the Sling POST servlet",
        Map.of(
            "path", prop("string", "Node path", true),
            "properties", prop("string", "Comma-separated key=value properties; Sling operators allowed in keys, e.g. cq:tags@TypeHint=String[]", true)
        )));

    tools.add(buildTool("aem_jcr_delete", "Delete a JCR node",
        Map.of(
            "path", prop("string", "Node path", true)
        )));

    return Map.of("tools", tools);
  }

  private ObjectNode buildTool(String name, String description, Map<String, Object> properties) {
    ObjectNode tool = mapper.createObjectNode();
    tool.put("name", name);
    tool.put("description", description);

    ObjectNode schema = mapper.createObjectNode();
    schema.put("type", "object");

    ObjectNode propsNode = mapper.createObjectNode();
    ArrayNode requiredNode = mapper.createArrayNode();

    for (Map.Entry<String, Object> entry : properties.entrySet()) {
      @SuppressWarnings("unchecked")
      Map<String, Object> propDef = (Map<String, Object>) entry.getValue();
      ObjectNode propNode = mapper.createObjectNode();
      propNode.put("type", (String) propDef.get("type"));
      propNode.put("description", (String) propDef.get("description"));
      propsNode.set(entry.getKey(), propNode);

      if (Boolean.TRUE.equals(propDef.get("required"))) {
        requiredNode.add(entry.getKey());
      }
    }

    schema.set("properties", propsNode);
    schema.set("required", requiredNode);
    tool.set("inputSchema", schema);

    return tool;
  }

  private Map<String, Object> prop(String type, String description, boolean required) {
    return Map.of("type", type, "description", description, "required", required);
  }

  private Object handleToolsCall(JsonNode params) throws Exception {
    initializeApis();

    String name = params.path("name").asText();
    JsonNode args = params.get("arguments");
    if (args == null) {
      args = mapper.createObjectNode();
    }

    Object result = switch (name) {
      case "aem_connect" -> handleConnect(args);
      case "aem_status" -> handleStatus();
      case "aem_workflow_list" -> handleWorkflowList(args);
      case "aem_workflow_start" -> handleWorkflowStart(args);
      case "aem_workflow_terminate" -> handleWorkflowTerminate(args);
      case "aem_workflow_models" -> handleWorkflowModels();
      case "aem_workflow_stats" -> handleWorkflowStats();
      case "aem_assets_list" -> handleAssetsList(args);
      case "aem_assets_get" -> handleAssetsGet(args);
      case "aem_assets_delete" -> handleAssetsDelete(args);
      case "aem_assets_move" -> handleAssetsMove(args);
      case "aem_assets_search" -> handleAssetsSearch(args);
      case "aem_folder_create" -> handleFolderCreate(args);
      case "aem_cf_list" -> handleCfList(args);
      case "aem_cf_get" -> handleCfGet(args);
      case "aem_cf_create" -> handleCfCreate(args);
      case "aem_cf_delete" -> handleCfDelete(args);
      case "aem_cf_export" -> handleCfExport(args);
      case "aem_tags_list" -> handleTagsList(args);
      case "aem_tags_namespaces" -> handleTagsNamespaces();
      case "aem_tags_create" -> handleTagsCreate(args);
      case "aem_tags_delete" -> handleTagsDelete(args);
      case "aem_tags_apply" -> handleTagsApply(args);
      case "aem_tags_usage" -> handleTagsUsage(args);
      case "aem_users_list" -> handleUsersList(args);
      case "aem_users_get" -> handleUsersGet(args);
      case "aem_users_create" -> handleUsersCreate(args);
      case "aem_users_delete" -> handleUsersDelete(args);
      case "aem_groups_list" -> handleGroupsList(args);
      case "aem_groups_members" -> handleGroupsMembers(args);
      case "aem_users_add_to_group" -> handleUsersAddToGroup(args);
      case "aem_replicate_activate" -> handleReplicateActivate(args);
      case "aem_replicate_deactivate" -> handleReplicateDeactivate(args);
      case "aem_replicate_status" -> handleReplicateStatus(args);
      case "aem_graphql_execute" -> handleGraphqlExecute(args);
      case "aem_graphql_persisted" -> handleGraphqlPersisted(args);
      case "aem_pages_list" -> handlePagesList(args);
      case "aem_pages_get" -> handlePagesGet(args);
      case "aem_pages_create" -> handlePagesCreate(args);
      case "aem_pages_delete" -> handlePagesDelete(args);
      case "aem_packages_list" -> handlePackagesList(args);
      case "aem_packages_build" -> handlePackagesBuild(args);
      case "aem_packages_install" -> handlePackagesInstall(args);
      case "aem_packages_get" -> handlePackagesGet(args);
      case "aem_packages_uninstall" -> handlePackagesUninstall(args);
      case "aem_packages_delete" -> handlePackagesDelete(args);
      case "aem_packages_upload" -> handlePackagesUpload(args);
      case "aem_packages_download" -> handlePackagesDownload(args);
      case "aem_recipe_site_launch" -> handleRecipeSiteLaunch(args);
      case "aem_recipe_content_backup" -> handleRecipeContentBackup(args);
      case "aem_recipe_asset_batch" -> handleRecipeAssetBatch(args);
      case "aem_recipe_user_onboard" -> handleRecipeUserOnboard(args);
      case "aem_recipe_package_migrate" -> handleRecipePackageMigrate(args);
      case "aem_oak_detect" -> handleOakDetect(args);
      case "aem_oak_check" -> handleOakCheck(args);
      case "aem_oak_compact" -> handleOakCompact(args);
      case "aem_oak_reindex" -> handleOakReindex(args);
      case "aem_oak_backup" -> handleOakBackup(args);
      case "aem_oak_upgrade" -> handleOakUpgrade(args);
      case "aem_query" -> handleQuery(args);
      case "aem_jcr_get" -> handleJcrGet(args);
      case "aem_jcr_save" -> handleJcrSave(args);
      case "aem_jcr_delete" -> handleJcrDelete(args);
      default -> throw new IllegalArgumentException("Unknown tool: " + name);
    };

    String json = mapper.writeValueAsString(result);
    return Map.of(
        "content", List.of(Map.of("type", "text", "text", json)),
        "isError", false
    );
  }

  // === Response Helpers ===

  private ObjectNode createSuccessResponse(JsonNode id, Object result) {
    ObjectNode response = mapper.createObjectNode();
    response.put("jsonrpc", "2.0");
    if (id != null) {
      response.set("id", id);
    }
    response.set("result", mapper.valueToTree(result));
    return response;
  }

  private ObjectNode createErrorResponse(JsonNode id, int code, String message) {
    ObjectNode response = mapper.createObjectNode();
    response.put("jsonrpc", "2.0");
    if (id != null) {
      response.set("id", id);
    }
    ObjectNode error = mapper.createObjectNode();
    error.put("code", code);
    error.put("message", message);
    response.set("error", error);
    return response;
  }

  // === Tool Handlers ===

  private Object handleConnect(JsonNode args) {
    String env = args.path("environment").asText("default");
    String url = args.path("url").asText(null);
    String username = args.path("username").asText(null);
    String password = args.path("password").asText(null);

    ConfigManager config = ConfigManager.getInstance();

    if (url != null) {
      config.setEnvironmentUrl(env, url);
    }
    if (username != null && password != null) {
      String basicAuth = java.util.Base64.getEncoder()
          .encodeToString((username + ":" + password).getBytes());
      config.setBasicAuth(env, basicAuth);
    }
    config.setActiveEnvironment(env);
    config.save();

    client = new AemApiClient();
    initializeApis();

    return Map.of(
        "status", "connected",
        "environment", env,
        "url", nullSafe(config.getActiveEnvironmentUrl())
    );
  }

  private Object handleStatus() {
    ConfigManager config = ConfigManager.getInstance();
    return Map.of(
        "connected", config.getActiveEnvironmentUrl() != null,
        "environment", nullSafe(config.getActiveEnvironment()),
        "url", nullSafe(config.getActiveEnvironmentUrl())
    );
  }

  private Object handleWorkflowList(JsonNode args) throws Exception {
    String status = args.path("status").asText(null);
    int limit = args.path("limit").asInt(50);

    WorkflowApi.WorkflowStatus ws = status != null
        ? WorkflowApi.WorkflowStatus.valueOf(status) : null;
    List<WorkflowApi.WorkflowInstance> instances = workflowApi.listInstances(ws, limit);

    return Map.of(
        "count", instances.size(),
        "workflows", instances.stream().map(i -> Map.of(
            "id", nullSafe(i.getId()),
            "model", nullSafe(i.getModelTitle()),
            "status", nullSafe(i.getStatus()),
            "payload", nullSafe(i.getPayload()),
            "initiator", nullSafe(i.getInitiator()),
            "currentStep", nullSafe(i.getCurrentStep())
        )).toList()
    );
  }

  private Object handleWorkflowStart(JsonNode args) throws Exception {
    String model = args.path("model").asText();
    String payload = args.path("payload").asText();

    WorkflowApi.WorkflowInstance instance = workflowApi.startWorkflow(model, payload);
    return Map.of(
        "success", true,
        "instanceId", nullSafe(instance.getId()),
        "status", nullSafe(instance.getStatus())
    );
  }

  private Object handleWorkflowTerminate(JsonNode args) throws Exception {
    String instanceId = args.path("instanceId").asText();
    boolean success = workflowApi.terminateWorkflow(instanceId);
    return Map.of("success", success, "instanceId", instanceId);
  }

  private Object handleWorkflowModels() throws Exception {
    List<WorkflowApi.WorkflowModel> models = workflowApi.listModels();
    return Map.of(
        "count", models.size(),
        "models", models.stream().map(m -> Map.of(
            "path", nullSafe(m.getPath()),
            "title", nullSafe(m.getTitle()),
            "description", nullSafe(m.getDescription()),
            "version", nullSafe(m.getVersion())
        )).toList()
    );
  }

  private Object handleWorkflowStats() throws Exception {
    WorkflowApi.WorkflowStats stats = workflowApi.getStatistics();
    return Map.of(
        "running", stats.getRunning(),
        "completed", stats.getCompleted(),
        "suspended", stats.getSuspended(),
        "aborted", stats.getAborted(),
        "stale", stats.getStale(),
        "pendingWorkItems", stats.getPendingWorkItems(),
        "availableModels", stats.getAvailableModels(),
        "total", stats.getTotal()
    );
  }

  private Object handleAssetsList(JsonNode args) throws Exception {
    String path = args.path("path").asText();
    int limit = args.path("limit").asInt(50);

    List<AssetsApi.Asset> assets = assetsApi.list(path, limit);
    return Map.of(
        "count", assets.size(),
        "path", path,
        "assets", assets.stream().map(a -> Map.of(
            "name", nullSafe(a.getName()),
            "title", nullSafe(a.getTitle()),
            "path", nullSafe(a.getPath()),
            "mimeType", nullSafe(a.getMimeType()),
            "modified", nullSafe(a.getModified())
        )).toList()
    );
  }

  private Object handleAssetsGet(JsonNode args) throws Exception {
    String path = args.path("path").asText();
    AssetsApi.Asset asset = assetsApi.get(path);
    return Map.of(
        "name", nullSafe(asset.getName()),
        "title", nullSafe(asset.getTitle()),
        "path", nullSafe(asset.getPath()),
        "mimeType", nullSafe(asset.getMimeType()),
        "description", nullSafe(asset.getDescription()),
        "created", nullSafe(asset.getCreated()),
        "modified", nullSafe(asset.getModified())
    );
  }

  private Object handleAssetsDelete(JsonNode args) throws Exception {
    String path = args.path("path").asText();
    boolean success = assetsApi.delete(path);
    return Map.of("success", success, "path", path);
  }

  private Object handleAssetsMove(JsonNode args) throws Exception {
    String source = args.path("source").asText();
    String destination = args.path("destination").asText();
    assetsApi.move(source, destination);
    return Map.of("success", true, "source", source, "destination", destination);
  }

  private Object handleAssetsSearch(JsonNode args) throws Exception {
    String query = args.path("query").asText();
    int limit = args.path("limit").asInt(20);

    List<AssetsApi.Asset> assets = assetsApi.search(query, limit);
    return Map.of(
        "query", query,
        "count", assets.size(),
        "results", assets.stream().map(a -> Map.of(
            "name", nullSafe(a.getName()),
            "path", nullSafe(a.getPath()),
            "mimeType", nullSafe(a.getMimeType())
        )).toList()
    );
  }

  private Object handleFolderCreate(JsonNode args) throws Exception {
    String parentPath = args.path("parentPath").asText();
    String name = args.path("name").asText();
    String title = args.path("title").asText(null);

    AssetsApi.Folder folder = assetsApi.createFolder(parentPath, name, title);
    return Map.of(
        "success", true,
        "name", nullSafe(folder.getName()),
        "path", nullSafe(folder.getPath())
    );
  }

  private Object handleCfList(JsonNode args) throws Exception {
    String path = args.path("path").asText();
    int limit = args.path("limit").asInt(50);

    List<ContentFragmentApi.ContentFragment> fragments = contentFragmentApi.list(path, limit);
    return Map.of(
        "count", fragments.size(),
        "path", path,
        "fragments", fragments.stream().map(cf -> Map.of(
            "name", nullSafe(cf.getName()),
            "title", nullSafe(cf.getTitle()),
            "path", nullSafe(cf.getPath()),
            "model", nullSafe(cf.getModel()),
            "modified", nullSafe(cf.getModified())
        )).toList()
    );
  }

  private Object handleCfGet(JsonNode args) throws Exception {
    String path = args.path("path").asText();
    ContentFragmentApi.ContentFragment cf = contentFragmentApi.get(path);
    return Map.of(
        "name", nullSafe(cf.getName()),
        "title", nullSafe(cf.getTitle()),
        "path", nullSafe(cf.getPath()),
        "model", nullSafe(cf.getModel()),
        "description", nullSafe(cf.getDescription()),
        "created", nullSafe(cf.getCreated()),
        "modified", nullSafe(cf.getModified())
    );
  }

  private Object handleCfCreate(JsonNode args) throws Exception {
    String parentPath = args.path("parentPath").asText();
    String name = args.path("name").asText();
    String model = args.path("model").asText();
    String title = args.path("title").asText(null);

    ContentFragmentApi.ContentFragment cf = contentFragmentApi.create(
        parentPath, name, model, title);
    return Map.of(
        "success", true,
        "name", nullSafe(cf.getName()),
        "path", nullSafe(cf.getPath())
    );
  }

  private Object handleCfDelete(JsonNode args) throws Exception {
    String path = args.path("path").asText();
    boolean success = contentFragmentApi.delete(path);
    return Map.of("success", success, "path", path);
  }

  private Object handleCfExport(JsonNode args) throws Exception {
    String path = args.path("path").asText();
    int limit = args.path("limit").asInt(100);

    String json = contentFragmentApi.exportToJson(path, limit);
    return Map.of("path", path, "export", mapper.readTree(json));
  }

  private Object handleTagsList(JsonNode args) throws Exception {
    String path = args.path("path").asText("/content/cq:tags");
    boolean recursive = args.path("recursive").asBoolean(false);
    int limit = args.path("limit").asInt(100);

    List<TagsApi.Tag> tags = tagsApi.listTags(path, recursive, limit);
    return Map.of(
        "count", tags.size(),
        "tags", tags.stream().map(t -> Map.of(
            "tagId", nullSafe(t.tagId()),
            "title", nullSafe(t.title()),
            "namespace", nullSafe(t.namespace()),
            "childCount", t.childCount()
        )).toList()
    );
  }

  private Object handleTagsNamespaces() throws Exception {
    List<TagsApi.TagNamespace> namespaces = tagsApi.listNamespaces();
    return Map.of(
        "count", namespaces.size(),
        "namespaces", namespaces.stream().map(ns -> Map.of(
            "id", nullSafe(ns.id()),
            "title", nullSafe(ns.title()),
            "path", nullSafe(ns.path()),
            "tagCount", ns.tagCount()
        )).toList()
    );
  }

  private Object handleTagsCreate(JsonNode args) throws Exception {
    String tagId = args.path("tagId").asText();
    String title = args.path("title").asText();
    String description = args.path("description").asText(null);

    TagsApi.Tag tag = tagsApi.createTag(tagId, title, description);
    return Map.of(
        "success", true,
        "tagId", nullSafe(tag.tagId()),
        "path", nullSafe(tag.path())
    );
  }

  private Object handleTagsDelete(JsonNode args) throws Exception {
    String tagId = args.path("tagId").asText();
    boolean force = args.path("force").asBoolean(false);

    boolean success = tagsApi.deleteTag(tagId, force);
    return Map.of("success", success, "tagId", tagId);
  }

  private Object handleTagsApply(JsonNode args) throws Exception {
    String contentPath = args.path("contentPath").asText();
    List<String> tags = new java.util.ArrayList<>();
    if (args.has("tags") && args.get("tags").isArray()) {
      for (JsonNode tag : args.get("tags")) {
        tags.add(tag.asText());
      }
    }
    boolean replace = args.path("replace").asBoolean(false);

    boolean success = tagsApi.applyTags(contentPath, tags, replace);
    return Map.of("success", success, "contentPath", contentPath, "tagsApplied", tags.size());
  }

  private Object handleTagsUsage(JsonNode args) throws Exception {
    String tagId = args.path("tagId").asText();
    int count = tagsApi.getTagUsageCount(tagId);
    return Map.of("tagId", tagId, "usageCount", count);
  }

  private Object handleUsersList(JsonNode args) throws Exception {
    String path = args.path("path").asText("/home/users");
    int limit = args.path("limit").asInt(50);

    List<UsersApi.User> users = usersApi.listUsers(path, limit);
    return Map.of(
        "count", users.size(),
        "users", users.stream().map(u -> Map.of(
            "id", nullSafe(u.id()),
            "displayName", nullSafe(u.displayName()),
            "email", nullSafe(u.email()),
            "disabled", u.disabled()
        )).toList()
    );
  }

  private Object handleUsersGet(JsonNode args) throws Exception {
    String userId = args.path("userId").asText();
    UsersApi.User user = usersApi.getUser(userId);
    List<String> groups = usersApi.getUserGroups(userId);

    return Map.of(
        "id", nullSafe(user.id()),
        "displayName", nullSafe(user.displayName()),
        "email", nullSafe(user.email()),
        "givenName", nullSafe(user.givenName()),
        "familyName", nullSafe(user.familyName()),
        "disabled", user.disabled(),
        "groups", groups
    );
  }

  private Object handleUsersCreate(JsonNode args) throws Exception {
    String userId = args.path("userId").asText();
    String password = args.path("password").asText();
    String email = args.path("email").asText(null);
    String givenName = args.path("givenName").asText(null);
    String familyName = args.path("familyName").asText(null);

    UsersApi.User user = usersApi.createUser(userId, password, email, givenName, familyName);
    return Map.of(
        "success", true,
        "id", nullSafe(user.id()),
        "path", nullSafe(user.path())
    );
  }

  private Object handleUsersDelete(JsonNode args) throws Exception {
    String userId = args.path("userId").asText();
    boolean success = usersApi.deleteUser(userId);
    return Map.of("success", success, "userId", userId);
  }

  private Object handleGroupsList(JsonNode args) throws Exception {
    int limit = args.path("limit").asInt(50);
    List<UsersApi.Group> groups = usersApi.listGroups(null, limit);

    return Map.of(
        "count", groups.size(),
        "groups", groups.stream().map(g -> Map.of(
            "id", nullSafe(g.id()),
            "displayName", nullSafe(g.displayName()),
            "memberCount", g.memberCount()
        )).toList()
    );
  }

  private Object handleGroupsMembers(JsonNode args) throws Exception {
    String groupId = args.path("groupId").asText();
    List<String> members = usersApi.getGroupMembers(groupId);
    return Map.of("groupId", groupId, "memberCount", members.size(), "members", members);
  }

  private Object handleUsersAddToGroup(JsonNode args) throws Exception {
    String userId = args.path("userId").asText();
    String groupId = args.path("groupId").asText();

    boolean success = usersApi.addUserToGroup(userId, groupId);
    return Map.of("success", success, "userId", userId, "groupId", groupId);
  }

  private Object handleReplicateActivate(JsonNode args) throws Exception {
    String path = args.path("path").asText();
    boolean success = replicationApi.publish(path, null);
    return Map.of("success", success, "path", path, "action", "activate");
  }

  private Object handleReplicateDeactivate(JsonNode args) throws Exception {
    String path = args.path("path").asText();
    boolean success = replicationApi.unpublish(path, null);
    return Map.of("success", success, "path", path, "action", "deactivate");
  }

  private Object handleReplicateStatus(JsonNode args) throws Exception {
    String path = args.path("path").asText();
    ReplicationApi.ReplicationStatus status = replicationApi.getStatus(path);
    return Map.of(
        "path", path,
        "published", status.isPublished(),
        "lastAction", nullSafe(status.getLastAction()),
        "lastPublished", nullSafe(status.getLastPublished()),
        "lastPublishedBy", nullSafe(status.getLastPublishedBy())
    );
  }

  private Object handleGraphqlExecute(JsonNode args) throws Exception {
    String query = args.path("query").asText();
    JsonNode result = graphqlApi.executeQuery(query);
    return mapper.convertValue(result, Map.class);
  }

  private Object handleGraphqlPersisted(JsonNode args) throws Exception {
    String endpoint = args.path("endpoint").asText();
    JsonNode result = graphqlApi.executePersistedQuery(endpoint);
    return mapper.convertValue(result, Map.class);
  }

  private Object handlePagesList(JsonNode args) throws Exception {
    String path = args.path("path").asText();
    int limit = args.path("limit").asInt(50);

    List<PagesApi.Page> pages = pagesApi.list(path, limit);
    return Map.of(
        "count", pages.size(),
        "path", path,
        "pages", pages.stream().map(p -> Map.of(
            "name", nullSafe(p.getName()),
            "title", nullSafe(p.getTitle()),
            "path", nullSafe(p.getPath()),
            "template", nullSafe(p.getTemplate())
        )).toList()
    );
  }

  private Object handlePagesGet(JsonNode args) throws Exception {
    String path = args.path("path").asText();
    PagesApi.Page page = pagesApi.get(path);
    return Map.of(
        "name", nullSafe(page.getName()),
        "title", nullSafe(page.getTitle()),
        "path", nullSafe(page.getPath()),
        "template", nullSafe(page.getTemplate()),
        "created", nullSafe(page.getCreated()),
        "modified", nullSafe(page.getModified())
    );
  }

  private Object handlePagesCreate(JsonNode args) throws Exception {
    String parentPath = args.path("parentPath").asText();
    String name = args.path("name").asText();
    String title = args.path("title").asText();
    String template = args.path("template").asText();

    PagesApi.Page page = pagesApi.create(parentPath, name, title, template);
    return Map.of(
        "success", true,
        "name", nullSafe(page.getName()),
        "path", nullSafe(page.getPath())
    );
  }

  private Object handlePagesDelete(JsonNode args) throws Exception {
    String path = args.path("path").asText();
    boolean success = pagesApi.delete(path);
    return Map.of("success", success, "path", path);
  }

  private Object handlePackagesList(JsonNode args) throws Exception {
    String group = args.path("group").asText(null);
    List<PackagesApi.Package> packages = packagesApi.list(group);
    return Map.of(
        "count", packages.size(),
        "packages", packages.stream().map(p -> Map.of(
            "name", nullSafe(p.getName()),
            "group", nullSafe(p.getGroup()),
            "version", nullSafe(p.getVersion()),
            "size", p.getSize()
        )).toList()
    );
  }

  private Object handlePackagesBuild(JsonNode args) throws Exception {
    String group = args.path("group").asText();
    String name = args.path("name").asText();
    boolean success = packagesApi.build(group, name);
    return Map.of("success", success, "group", group, "name", name, "action", "build");
  }

  private Object handlePackagesInstall(JsonNode args) throws Exception {
    String group = args.path("group").asText();
    String name = args.path("name").asText();
    boolean success = packagesApi.install(group, name);
    return Map.of("success", success, "group", group, "name", name, "action", "install");
  }

  private Object handlePackagesGet(JsonNode args) throws Exception {
    String group = args.path("group").asText();
    String name = args.path("name").asText();
    PackagesApi.Package p = packagesApi.get(group, name);
    return Map.of(
        "name", nullSafe(p.getName()),
        "group", nullSafe(p.getGroup()),
        "version", nullSafe(p.getVersion()),
        "description", nullSafe(p.getDescription()),
        "path", nullSafe(p.getPath()),
        "size", p.getSize(),
        "installed", p.isInstalled(),
        "built", p.isBuilt()
    );
  }

  private Object handlePackagesUninstall(JsonNode args) throws Exception {
    String group = args.path("group").asText();
    String name = args.path("name").asText();
    boolean success = packagesApi.uninstall(group, name);
    return Map.of("success", success, "group", group, "name", name, "action", "uninstall");
  }

  private Object handlePackagesDelete(JsonNode args) throws Exception {
    String group = args.path("group").asText();
    String name = args.path("name").asText();
    boolean success = packagesApi.delete(group, name);
    return Map.of("success", success, "group", group, "name", name, "action", "delete");
  }

  private Object handlePackagesUpload(JsonNode args) throws Exception {
    String path = args.path("path").asText();
    Path zip = Paths.get(path);
    if (!Files.exists(zip)) {
      return Map.of("success", false, "error", "File not found: " + path);
    }
    PackagesApi.Package p = packagesApi.upload(zip);
    return Map.of(
        "success", true,
        "name", nullSafe(p.getName()),
        "group", nullSafe(p.getGroup()),
        "version", nullSafe(p.getVersion()),
        "installed", p.isInstalled()
    );
  }

  private Object handlePackagesDownload(JsonNode args) throws Exception {
    String group = args.path("group").asText();
    String name = args.path("name").asText();
    String destination = args.path("destination").asText(".");
    String fileName = args.path("fileName").asText(null);
    if (fileName == null || fileName.isEmpty()) {
      fileName = name + ".zip";
    }
    Path dir = Paths.get(destination);
    Files.createDirectories(dir);
    Path file = dir.resolve(fileName);
    boolean success = packagesApi.download(group, name, file);
    return Map.of(
        "success", success,
        "group", group,
        "name", name,
        "path", file.toAbsolutePath().toString()
    );
  }

  private Object handleRecipeSiteLaunch(JsonNode args) throws Exception {
    String sitePath = args.path("sitePath").asText();
    String title = args.path("title").asText(null);
    String template = args.path("template").asText(
        "/conf/core-components-examples/settings/wcm/templates/content-page");
    boolean publish = args.path("publish").asBoolean(true);
    return recipeResult(new RecipeEngine().siteLaunch(sitePath, title, template, publish));
  }

  private Object handleRecipeContentBackup(JsonNode args) throws Exception {
    String path = args.path("path").asText();
    String outputDir = args.path("outputDir").asText("./backup");
    String group = args.path("group").asText("backups");
    return recipeResult(new RecipeEngine().contentBackup(path, outputDir, group));
  }

  private Object handleRecipeAssetBatch(JsonNode args) throws Exception {
    String localPath = args.path("localPath").asText();
    String destPath = args.path("destPath").asText();
    String tags = args.path("tags").asText(null);
    boolean publish = args.path("publish").asBoolean(true);
    return recipeResult(new RecipeEngine().assetBatch(localPath, destPath, tags, publish));
  }

  private Object handleRecipeUserOnboard(JsonNode args) throws Exception {
    String userId = args.path("userId").asText();
    String password = args.path("password").asText();
    String email = args.path("email").asText(null);
    String groups = args.path("groups").asText("contributors");
    return recipeResult(new RecipeEngine().userOnboard(userId, password, email, groups));
  }

  private Object handleRecipePackageMigrate(JsonNode args) throws Exception {
    String name = args.path("name").asText();
    String group = args.path("group").asText("my_packages");
    String targetUrl = args.path("targetUrl").asText(null);
    String targetAuth = args.path("targetAuth").asText(null);
    String targetToken = args.path("targetToken").asText(null);
    boolean install = args.path("install").asBoolean(true);
    return recipeResult(new RecipeEngine().packageMigrate(
        name, group, targetUrl, targetAuth, targetToken, install));
  }

  private ObjectNode recipeResult(RecipeResult result) {
    ObjectNode node = mapper.createObjectNode();
    node.put("success", result.success());
    ArrayNode steps = node.putArray("steps");
    result.steps().forEach(steps::add);
    if (result.error() != null) {
      node.put("error", result.error());
    }
    return node;
  }

  // Oak maintenance (oak-run / oak-upgrade)

  private Object handleOakDetect(JsonNode args) {
    try {
      String version = OakVersionDetector.oakCoreVersion(new AemApiClient());
      if (version == null) {
        return Map.of("found", false,
            "hint", "org.apache.jackrabbit.oak-core bundle not found in /system/console/bundles.json");
      }
      return Map.of("found", true, "oakVersion", version,
          "oakRunCoordinate", "org.apache.jackrabbit:oak-run:" + version,
          "persistWith", "aem-api config defaults --oak-run-jar /path/to/oak-run.jar");
    } catch (Exception e) {
      return Map.of("found", false, "error", nullSafe(e.getMessage()),
          "hint", "/system/console/bundles.json needs a session with console access");
    }
  }

  private Object handleOakCheck(JsonNode args) {
    String jar = args.path("jar").asText(null);
    String store = args.path("store").asText(null);
    String fds = args.path("fdsPath").asText(null);
    String heap = args.path("heap").asText(null);
    boolean force = args.path("force").asBoolean(false);
    if (store == null) {
      return Map.of("error", "store is required");
    }
    if (!OakOfflineGuard.requireStopped(force)) {
      return Map.of("refused", true, "reason", "local AEM appears to be running; stop it or pass force");
    }
    try {
      String jarPath = OakJarResolver.resolve(jar, "AEM_API_OAK_RUN", "oakRunJar", "oak-run");
      return oakResult(OakCommand.CheckCommand.buildArgs(jarPath, heap, store, fds));
    } catch (IllegalStateException e) {
      return Map.of("error", e.getMessage());
    }
  }

  private Object handleOakCompact(JsonNode args) {
    String jar = args.path("jar").asText(null);
    String store = args.path("store").asText(null);
    String fds = args.path("fdsPath").asText(null);
    String heap = args.path("heap").asText(null);
    boolean force = args.path("force").asBoolean(false);
    if (store == null) {
      return Map.of("error", "store is required");
    }
    if (!OakOfflineGuard.requireStopped(force)) {
      return Map.of("refused", true, "reason", "local AEM appears to be running; stop it or pass force");
    }
    try {
      String jarPath = OakJarResolver.resolve(jar, "AEM_API_OAK_RUN", "oakRunJar", "oak-run");
      return oakResult(OakCommand.CompactCommand.buildArgs(jarPath, heap, store, fds));
    } catch (IllegalStateException e) {
      return Map.of("error", e.getMessage());
    }
  }

  private Object handleOakReindex(JsonNode args) {
    String jar = args.path("jar").asText(null);
    String store = args.path("store").asText(null);
    String indexPaths = args.path("indexPaths").asText(null);
    String fds = args.path("fdsPath").asText(null);
    String heap = args.path("heap").asText(null);
    boolean force = args.path("force").asBoolean(false);
    if (store == null) {
      return Map.of("error", "store is required");
    }
    if (indexPaths == null || indexPaths.isBlank()) {
      return Map.of("error", "indexPaths is required (e.g. /oak:index/cqPageLucene)");
    }
    if (!OakOfflineGuard.requireStopped(force)) {
      return Map.of("refused", true, "reason", "local AEM appears to be running; stop it or pass force");
    }
    try {
      String jarPath = OakJarResolver.resolve(jar, "AEM_API_OAK_RUN", "oakRunJar", "oak-run");
      List<String> cmd = OakCommand.IndexCommand.buildArgs(jarPath, heap, store, fds,
          false, false, true, indexPaths);
      if (cmd == null) {
        return Map.of("error", "invalid index arguments");
      }
      return oakResult(cmd);
    } catch (IllegalStateException e) {
      return Map.of("error", e.getMessage());
    }
  }

  private Object handleOakBackup(JsonNode args) {
    String jar = args.path("jar").asText(null);
    String store = args.path("store").asText(null);
    String target = args.path("target").asText(null);
    String heap = args.path("heap").asText(null);
    boolean force = args.path("force").asBoolean(false);
    if (store == null || target == null) {
      return Map.of("error", "store and target are required");
    }
    if (!OakOfflineGuard.requireStopped(force)) {
      return Map.of("refused", true, "reason", "local AEM appears to be running; stop it or pass force");
    }
    try {
      String jarPath = OakJarResolver.resolve(jar, "AEM_API_OAK_RUN", "oakRunJar", "oak-run");
      return oakResult(OakCommand.BackupCommand.buildArgs(jarPath, heap, store, target));
    } catch (IllegalStateException e) {
      return Map.of("error", e.getMessage());
    }
  }

  private Object handleOakUpgrade(JsonNode args) {
    String jar = args.path("jar").asText(null);
    String source = args.path("source").asText(null);
    String target = args.path("target").asText(null);
    String include = args.path("include").asText(null);
    String exclude = args.path("exclude").asText(null);
    String heap = args.path("heap").asText(null);
    boolean force = args.path("force").asBoolean(false);
    if (source == null || target == null) {
      return Map.of("error", "source and target are required");
    }
    if (!OakOfflineGuard.requireStopped(force)) {
      return Map.of("refused", true, "reason", "local AEM appears to be running; stop it or pass force");
    }
    try {
      String jarPath = OakJarResolver.resolve(jar, "AEM_API_OAK_UPGRADE", "oakUpgradeJar", "oak-upgrade");
      return oakResult(OakUpgradeCommand.buildArgs(jarPath, heap, source, target,
          include, exclude, null, false, null, null));
    } catch (IllegalStateException e) {
      return Map.of("error", e.getMessage());
    }
  }

  private Object handleQuery(JsonNode args) throws Exception {
    String path = args.path("path").asText(null);
    String type = args.path("type").asText(null);
    String rawParams = args.path("params").asText(null);
    int limit = args.path("limit").asInt(20);

    List<String> params = new ArrayList<>();
    if (rawParams != null && !rawParams.isBlank()) {
      for (String part : rawParams.split(",")) {
        if (!part.isBlank()) {
          params.add(part.trim());
        }
      }
    }

    JsonNode response = queryApi.search(path, type, params, limit);
    List<String> paths = QueryApi.hitPaths(response);
    return Map.of(
        "total", response.path("total").asInt(paths.size()),
        "shown", paths.size(),
        "hits", paths
    );
  }

  private Object handleJcrGet(JsonNode args) throws Exception {
    String path = args.path("path").asText(null);
    int depth = args.path("depth").asInt(1);
    if (path == null || path.isBlank()) {
      return Map.of("error", "path is required");
    }
    return jcrApi.getNode(path, depth);
  }

  private Object handleJcrSave(JsonNode args) throws Exception {
    String path = args.path("path").asText(null);
    String rawProps = args.path("properties").asText(null);
    if (path == null || path.isBlank() || rawProps == null || rawProps.isBlank()) {
      return Map.of("error", "path and properties are required");
    }
    Map<String, Object> props = new LinkedHashMap<>();
    for (String part : rawProps.split(",")) {
      int eq = part.indexOf('=');
      if (eq > 0) {
        props.put(part.substring(0, eq).trim(), part.substring(eq + 1));
      }
    }
    if (props.isEmpty()) {
      return Map.of("error", "no valid key=value properties parsed");
    }
    return jcrApi.saveNode(path, props);
  }

  private Object handleJcrDelete(JsonNode args) throws Exception {
    String path = args.path("path").asText(null);
    if (path == null || path.isBlank()) {
      return Map.of("error", "path is required");
    }
    boolean deleted = jcrApi.deleteNode(path);
    return Map.of("deleted", deleted, "path", path);
  }

  private ObjectNode oakResult(List<String> command) {
    OakToolRunner.OakResult result = OakToolRunner.runCaptured(command);
    ObjectNode node = mapper.createObjectNode();
    node.put("command", String.join(" ", command));
    node.put("exitCode", result.exitCode());
    node.put("output", result.output());
    return node;
  }

  private String nullSafe(String value) {
    return value != null ? value : "";
  }
}
