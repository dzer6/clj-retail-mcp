(ns user
  "Development namespace for REPL-driven development"
  (:require [retail.mcp-server.retail-client :as client]
            [retail.mcp-server.tools :as tools]
            [clojure.tools.namespace.repl :refer [refresh]]
            [clojure.tools.logging :as log]))

(defonce server (atom nil))

(defn start-server
  "Start the MCP server in development mode"
  ([]
   (start-server 3001))
  ([port]
   (when-let [s @server]
     (when-let [stop-fn (:stop s)]
       (stop-fn)))
   (reset! server {:status "stdio-mode"})
   (log/infof "Development server started on port %d" port)))

(defn stop-server
  "Stop the MCP server"
  []
  (reset! server nil)
  (log/info "Development server stopped"))

(defn restart-server
  "Restart the server after refreshing code"
  []
  (when @server
    (stop-server))
  (refresh)
  (start-server))

(defn test-api-connection
  "Test connection to Retail API"
  []
  (log/info "Testing Retail API connection...")
  (let [result (client/list-collections :limit 1)]
    (if (:success result)
      (do
        (log/info "✓ API connection successful")
        (println "Collections found:" (count (get-in result [:data :collections] []))))
      (do
        (log/error "✗ API connection failed:" (:message result))
        (println "Error details:" result))))
  nil)

(defn list-tools
  "List all available MCP tools"
  []
  (println "Available MCP Tools:")
  (doseq [tool (tools/all-tools)]
    (println (format "- %s: %s" (:name tool) (:description tool))))
  nil)

(comment
  ;; Development commands
  (start-server 3001)
  (stop-server)
  (restart-server)
  (test-api-connection)
  (list-tools)

  ;; Test individual client functions
  (client/list-collections :limit 5)
  (client/get-collection "some-collection-id")

  ;; Test tools
  (let [tool (tools/tool-by-name "collections_get")
        result ((:handler tool) {:page 0 :limit 3})]
    result))
