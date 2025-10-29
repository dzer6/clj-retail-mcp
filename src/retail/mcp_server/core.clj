(ns retail.mcp-server.core
  "Main MCP server for Retail API integration"
  (:gen-class)
  (:require [retail.mcp-server.tools :as tools]
            [retail.mcp-server.retail-client :as client]
            [clojure.tools.logging :as log]
            [aero.core :as aero]
            [clojure.java.io :as io]
            [jsonista.core :as json]))

(defn load-config []
  (aero/read-config (io/resource "config.edn")))

;; MCP Protocol Handlers

(defn handle-initialize
  "Handle MCP initialize request"
  [params]
  (log/info "MCP server initializing with params:" params)
  (let [config (load-config)
        server-info (:mcp-server config)]
    {:result {:protocolVersion "2024-11-05"
              :capabilities {:resources {}
                             :tools {}
                             :prompts {}}
              :serverInfo server-info}}))

(defn handle-list-tools
  "Handle MCP list_tools request"
  [_params]
  {:result {:tools (mapv (fn [tool]
                           {:name (:name tool)
                            :description (:description tool)
                            :inputSchema {:type "object"
                                          :properties (reduce (fn [acc param]
                                                                (assoc acc (keyword (:name param))
                                                                       {:type (:type param)
                                                                        :description (:description param)}))
                                                              {}
                                                              (:parameters tool))
                                          :required (mapv :name
                                                          (filter :required (:parameters tool)))}})
                         (tools/all-tools))}})

(defn handle-call-tool
  "Handle MCP tools/call request"
  [params]
  (let [{:keys [name arguments]} params]
    (log/info "HANDLE-CALL-TOOL: Starting tool call: %s with args: %s" name arguments)
    (if-let [tool (tools/tool-by-name name)]
      (try
        (log/info "HANDLE-CALL-TOOL: Found tool %s, executing handler" name)
        (let [result ((:handler tool) arguments)]
          (log/info "HANDLE-CALL-TOOL: Tool %s completed with result keys: %s" name (keys result))
          result)
        (catch Exception e
          (log/errorf e "Tool %s failed with error: %s" name (.getMessage e))
          {:error {:code -32603
                   :message (str "Tool execution failed: " (.getMessage e))}}))
      (do
        (log/warnf "Unknown tool requested: %s" name)
        {:error {:code -32601
                 :message (str "Tool not found: " name)}}))))

(defn handle-list-resources
  "Handle MCP resources/list request"
  [_params]
  {:result {:resources [{:uri "retail://api-status"
                         :name "API Status"
                         :description "Current status of Retail API connection"
                         :mimeType "text/plain"}]}})

(defn handle-read-resource
  "Handle MCP resources/read request"
  [params]
  (let [{:keys [uri]} params]
    (case uri
      "retail://api-status"
      (try
        (let [result (client/list-collections :limit 1)]
          {:result {:contents [{:uri uri
                                :mimeType "text/plain"
                                :text (if (:success result)
                                        "Retail API: Connected and operational"
                                        (str "Retail API: Connection failed - " (:message result)))}]}})
        (catch Exception e
          {:result {:contents [{:uri uri
                                :mimeType "text/plain"
                                :text (str "Retail API: Connection error - " (.getMessage e))}]}}))

      {:error {:code -32601
               :message (str "Resource not found: " uri)}})))

(defn handle-list-prompts
  "Handle MCP prompts/list request"
  [_params]
  {:result {:prompts [{:name "retail-order-assistant"
                       :description "Assistant for creating Retail orders with proper validation"
                       :arguments [{:name "collection_id"
                                    :description "ID of the collection to order from"
                                    :required true}]}]}})

(defn handle-get-prompt
  "Handle MCP prompts/get request"
  [params]
  (let [{:keys [name arguments]} params]
    (case name
      "retail-order-assistant"
      (let [{:keys [collection_id]} arguments]
        {:result {:description "Retail Order Creation Assistant"
                  :messages [{:role "user"
                              :content {:type "text"
                                        :text (str "I need help creating an order for collection: " collection_id
                                                   ". Please guide me through:\n"
                                                   "1. Available products in this collection\n"
                                                   "2. Required order details (products, quantities, currency)\n"
                                                   "3. Optional delivery date\n"
                                                   "4. Order validation and submission\n\n"
                                                   "Use the available tools to fetch collection information and create the order.")}}]}})

      {:error {:code -32601
               :message (str "Prompt not found: " name)}})))

;; JSON-RPC Protocol Support
(def json-mapper (json/object-mapper {:decode-key-fn true :encode-key-fn name}))

(defn send-response
  "Send JSON-RPC response to stdout"
  [id result error]
  (log/info "SEND-RESPONSE: Preparing response id=%s has-result=%s has-error=%s" id (some? result) (some? error))
  (let [response (cond-> {:jsonrpc "2.0" :id id}
                   result (assoc :result result)
                   error (assoc :error error))]
    (log/info "SEND-RESPONSE: Writing response to stdout")
    (println (json/write-value-as-string response json-mapper))
    (.flush *out*)
    (log/info "SEND-RESPONSE: Response sent and flushed")))

(defn handle-request
  "Handle incoming JSON-RPC request"
  [request]
  (let [{:keys [id method params]} request
        thread-id (.getName (Thread/currentThread))]
    (log/info "HANDLE-REQUEST: [%s] Received method=%s id=%s" thread-id method id)
    (log/debug "HANDLE-REQUEST: [%s] Full params: %s" thread-id params)
    (try
      (case method
        "initialize"
        (let [result (handle-initialize params)]
          (send-response id (:result result) nil))

        "tools/list"
        (let [result (handle-list-tools params)]
          (send-response id (:result result) nil))

        "tools/call"
        (do
          (log/info "HANDLE-REQUEST: Processing tools/call")
          (let [result (handle-call-tool params)]
            (log/info "HANDLE-REQUEST: tools/call completed, sending response")
            (if (:error result)
              (do
                (log/info "HANDLE-REQUEST: Sending error response")
                (send-response id nil (:error result)))
              (do
                (log/info "HANDLE-REQUEST: Sending success response")
                (send-response id (:result result) nil)))))

        "resources/list"
        (let [result (handle-list-resources params)]
          (send-response id (:result result) nil))

        "resources/read"
        (let [result (handle-read-resource params)]
          (if (:error result)
            (send-response id nil (:error result))
            (send-response id (:result result) nil)))

        "prompts/list"
        (let [result (handle-list-prompts params)]
          (send-response id (:result result) nil))

        "prompts/get"
        (let [result (handle-get-prompt params)]
          (if (:error result)
            (send-response id nil (:error result))
            (send-response id (:result result) nil)))

        "notifications/initialized"
        ;; MCP notification - no response needed
        nil

        ;; Unknown method
        (send-response id nil {:code -32601 :message (str "Method not found: " method)}))

      (catch Exception e
        (log/errorf e "Error handling request: %s" (.getMessage e))
        (send-response id nil {:code -32603 :message "Internal error"})))))

(defn start-stdio-server
  "Start MCP server using stdio transport"
  []
  (log/info "STDIO-SERVER: Starting Retail MCP Server (stdio mode)")
  (log/debug "STDIO-SERVER: Thread: %s, JVM: %s"
             (.getName (Thread/currentThread)) (System/getProperty "java.version"))
  (let [reader (io/reader *in*)]
    (loop []
      (log/debug "STDIO-SERVER: Waiting for input...")
      (let [should-continue
            (try
              (when-let [line (.readLine reader)]
                (log/info "STDIO-SERVER: Received line: %s" (if (> (count line) 200)
                                                              (str (subs line 0 200) "...")
                                                              line))
                (try
                  (let [request (json/read-value line json-mapper)]
                    (log/info "STDIO-SERVER: Parsed JSON request, calling handle-request")
                    (handle-request request)
                    (log/info "STDIO-SERVER: handle-request completed"))
                  (catch Exception e
                    (log/errorf e "Failed to parse JSON-RPC request: %s" line)
                    (send-response nil nil {:code -32700 :message "Parse error"})))
                true) ; Continue loop
              (catch java.io.IOException e
                (log/warn "STDIO-SERVER: Input stream closed: %s (connection terminated)" (.getMessage e))
                (log/debug "STDIO-SERVER: Connection drop - Thread: %s"
                           (.getName (Thread/currentThread)))
                false) ; End loop
              (catch Exception e
                (log/error e "STDIO-SERVER: Unexpected error in main loop: %s" (.getMessage e))
                (log/debug "STDIO-SERVER: Exception - Thread: %s"
                           (.getName (Thread/currentThread)))
                false))] ; End loop
        (when should-continue (recur))))))

(defn -main
  "Main entry point"
  [& _args]
  (let [config (load-config)]
    (log/info "Starting Retail MCP Server...")
    (log/infof "Configuration: %s" (dissoc config :retail-api))

    ;; Validate API key is configured
    (let [api-key (get-in config [:retail-api :api-key])
          base-url (get-in config [:retail-api :base-url])]
      (log/info "STARTUP: Environment check - API key: %s, Base URL: %s"
                (if api-key "configured" "MISSING") base-url)
      (when-not api-key
        (log/error "STARTUP: RETAIL_API_KEY environment variable not set - MCP tools will fail"))
      (when (= api-key "NOT_SET")
        (log/error "STARTUP: RETAIL_API_KEY is set to 'NOT_SET' placeholder - update with real API key")))

    ;; Add shutdown hook
    (.addShutdownHook (Runtime/getRuntime)
                      (Thread. (fn []
                                 (log/info "Shutting down Retail MCP Server...")
                                 (log/info "Server shutdown complete"))))

    ;; Start stdio MCP server
    (start-stdio-server)))
