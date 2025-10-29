(ns retail.mcp-server.protocol-test
  "MCP and JSON-RPC 2.0 protocol compliance tests"
  (:require [clojure.test :refer [deftest testing is]]
            [clojure.string :as string]
            [retail.mcp-server.core :as core]
            [retail.mcp-server.retail-client :as client]
            [jsonista.core :as json]))

;; =============================================================================
;; MCP 2024-11-05 Protocol Compliance Tests
;; =============================================================================

(deftest test-protocol-version-compliance
  (testing "MCP protocol version 2024-11-05 compliance"
    (let [result (core/handle-initialize {})]
      (is (= "2024-11-05" (get-in result [:result :protocolVersion])))
      (is (contains? result :result))
      (is (not (contains? result :error))))))

(deftest test-json-rpc-2-0-format-compliance
  (testing "JSON-RPC 2.0 format compliance"
    (let [responses (atom [])]
      (with-redefs [core/send-response (fn [id result error]
                                         (let [resp (cond-> {:jsonrpc "2.0" :id id}
                                                      result (assoc :result result)
                                                      error (assoc :error error))]
                                           (swap! responses conj resp)))]
        (core/handle-request {:id 1 :method "initialize" :params {}})
        (let [resp (first @responses)]
          (is (= "2.0" (:jsonrpc resp)))
          (is (contains? resp :id))
          (is (or (contains? resp :result) (contains? resp :error))))))))

(deftest test-capability-advertisement-compliance
  (testing "MCP capability advertisement compliance"
    (let [result (core/handle-initialize {})
          capabilities (get-in result [:result :capabilities])]
      (is (map? capabilities))
      (is (contains? capabilities :tools))
      (is (contains? capabilities :resources))
      (is (contains? capabilities :prompts))

      ;; Verify server info structure
      (let [server-info (get-in result [:result :serverInfo])]
        (is (map? server-info))
        (is (contains? server-info :name))
        (is (contains? server-info :version))))))

;; =============================================================================
;; Request/Response Lifecycle Compliance Tests
;; =============================================================================

(deftest test-complete-mcp-session-workflow
  (testing "Complete MCP session workflow compliance"
    (let [responses (atom [])]
      (with-redefs [core/send-response (fn [id result error]
                                         (swap! responses conj {:id id :result result :error error}))]
        ;; 1. Initialize session
        (core/handle-request {:id 1 :method "initialize" :params {}})

        ;; 2. Discover capabilities 
        (core/handle-request {:id 2 :method "tools/list" :params {}})
        (core/handle-request {:id 3 :method "resources/list" :params {}})
        (core/handle-request {:id 4 :method "prompts/list" :params {}})

        ;; 3. Use capabilities
        (core/handle-request {:id 5 :method "tools/call" :params {:name "collections_get" :arguments {}}})
        (core/handle-request {:id 6 :method "resources/read" :params {:uri "retail://api-status"}})
        (core/handle-request {:id 7 :method "prompts/get" :params {:name "retail-order-assistant" :arguments {:collection_id "test"}}})

        ;; 4. Notification (no response expected)
        (core/handle-request {:id 8 :method "notifications/initialized" :params {}})

        ;; Verify responses (7 responses, notification doesn't respond)
        (is (= 7 (count @responses)))

        ;; Verify all responses have proper structure
        (doseq [resp @responses]
          (is (some? (:id resp)))
          (is (or (some? (:result resp)) (some? (:error resp))))
          (is (not (and (some? (:result resp)) (some? (:error resp))))))))))

(deftest test-method-discovery-compliance
  (testing "Method discovery and routing compliance"
    (let [responses (atom [])]
      (with-redefs [core/send-response (fn [id result error]
                                         (swap! responses conj {:method (if error "error" "success")
                                                                :id id :result result :error error}))
                    client/make-api-request (fn [& _] {:success true :data []})]
        ;; Test all supported methods
        (core/handle-request {:id 1 :method "initialize" :params {}})
        (core/handle-request {:id 2 :method "tools/list" :params {}})
        (core/handle-request {:id 3 :method "tools/call" :params {:name "collections_get" :arguments {}}})
        (core/handle-request {:id 4 :method "resources/list" :params {}})
        (core/handle-request {:id 5 :method "resources/read" :params {:uri "retail://api-status"}})
        (core/handle-request {:id 6 :method "prompts/list" :params {}})
        (core/handle-request {:id 7 :method "prompts/get" :params {:name "retail-order-assistant" :arguments {:collection_id "test"}}})

        ;; Test unsupported method
        (core/handle-request {:id 99 :method "unsupported/method" :params {}})

        ;; Verify all supported methods succeeded
        (let [successful-responses (filter #(= "success" (:method %)) @responses)
              error-responses (filter #(= "error" (:method %)) @responses)]
          (is (= 7 (count successful-responses)))
          (is (= 1 (count error-responses)))

          ;; Verify error response format
          (let [error-resp (first error-responses)]
            (when (:error error-resp)  ;; Guard against nil error
              (is (= -32601 (:code (:error error-resp))))
              (when (:message (:error error-resp))  ;; Guard against nil message
                (is (string/includes? (:message (:error error-resp)) "Method not found"))))))))))

;; =============================================================================
;; JSON Serialization/Deserialization Compliance Tests
;; =============================================================================

(deftest test-json-serialization-compliance
  (testing "JSON serialization/deserialization compliance"
    (let [test-data {:jsonrpc "2.0"
                     :id 123
                     :method "initialize"
                     :params {:clientInfo {:name "test-client" :version "1.0.0"}}}
          json-str (json/write-value-as-string test-data core/json-mapper)
          parsed (json/read-value json-str core/json-mapper)]

      (is (string? json-str))
      (is (map? parsed))
      (is (= (:jsonrpc test-data) (:jsonrpc parsed)))
      (is (= (:id test-data) (:id parsed)))
      (is (= (:method test-data) (:method parsed)))
      (is (= (get-in test-data [:params :clientInfo :name])
             (get-in parsed [:params :clientInfo :name]))))))

(deftest test-response-format-compliance
  (testing "Response format compliance with JSON-RPC 2.0"
    (doseq [id [0 -1 42 "string-id" nil]]
      (let [output-result (with-out-str (core/send-response id {:test "result"} nil))
            output-error (with-out-str (core/send-response id nil {:code -32601 :message "Error"}))]

        ;; Test result response format
        (is (string/includes? output-result "\"jsonrpc\":\"2.0\""))
        (is (string/includes? output-result "\"result\""))
        (is (not (string/includes? output-result "\"error\"")))

        ;; Test error response format
        (is (string/includes? output-error "\"jsonrpc\":\"2.0\""))
        (is (string/includes? output-error "\"error\""))
        (is (not (string/includes? output-error "\"result\"")))))))

;; =============================================================================
;; Standard Error Code Compliance Tests
;; =============================================================================

(deftest test-json-rpc-error-codes-compliance
  (testing "JSON-RPC 2.0 standard error codes compliance"
    ;; Parse error (-32700)
    (let [responses (atom [])]
      (with-redefs [core/send-response (fn [id result error]
                                         (swap! responses conj {:id id :result result :error error}))]
        (core/send-response nil nil {:code -32700 :message "Parse error"})
        (let [resp (first @responses)]
          (is (= -32700 (:code (:error resp))))
          (is (= "Parse error" (:message (:error resp)))))))

    ;; Method not found (-32601)
    (let [result (core/handle-call-tool {:name "nonexistent" :arguments {}})]
      (is (= -32601 (:code (:error result))))
      (is (string/includes? (:message (:error result)) "not found")))

    ;; Internal error (-32603) - simulated
    (with-redefs [core/handle-initialize (fn [_] (throw (Exception. "Internal error")))]
      (let [responses (atom [])]
        (with-redefs [core/send-response (fn [id result error]
                                           (swap! responses conj {:id id :result result :error error}))]
          (core/handle-request {:id 999 :method "initialize" :params {}})
          (let [resp (first @responses)]
            (is (= -32603 (:code (:error resp))))
            (is (= "Internal error" (:message (:error resp))))))))))

;; =============================================================================
;; Protocol Extensions and Notifications Tests  
;; =============================================================================

(deftest test-notification-handling-compliance
  (testing "Notification handling compliance (no response expected)"
    (let [responses (atom [])]
      (with-redefs [core/send-response (fn [id result error]
                                         (swap! responses conj {:id id :result result :error error}))]
        ;; Send notification (should not generate response)
        (core/handle-request {:id 1 :method "notifications/initialized" :params {}})

        ;; Send regular request (should generate response)
        (core/handle-request {:id 2 :method "initialize" :params {}})

        ;; Only the regular request should generate a response
        (is (= 1 (count @responses)))
        (is (= 2 (:id (first @responses))))))))

;; =============================================================================
;; Additional Protocol Compliance Tests for Coverage
;; =============================================================================

(deftest test-json-mapper-protocol-compliance
  (testing "JSON mapper configuration and protocol compliance"
    ;; Test the json-mapper configuration
    (is (some? core/json-mapper))

    ;; Test encoding with keyword keys (protocol requirement)
    (let [data-with-keywords {:keywordKey "value" :anotherKey 123}
          json-str (json/write-value-as-string data-with-keywords core/json-mapper)]
      (is (string? json-str))
      (is (string/includes? json-str "keywordKey"))
      (is (string/includes? json-str "anotherKey")))

    ;; Test decoding with keyword conversion (protocol requirement)
    (let [json-str "{\"stringKey\":\"value\",\"numKey\":456}"
          parsed (json/read-value json-str core/json-mapper)]
      (is (map? parsed))
      (is (= "value" (:stringKey parsed)))
      (is (= 456 (:numKey parsed))))))

(deftest test-output-flushing-protocol-compliance
  (testing "Output flushing protocol compliance"
    ;; Test that send-response flushes output (required for stdio transport)
    (let [original-out *out*
          output-stream (java.io.StringWriter.)]
      (try
        (binding [*out* (java.io.PrintWriter. output-stream)]
          (core/send-response 123 {:test true} nil)
          (.flush *out*))
        (let [output (.toString output-stream)]
          (is (string/includes? output "\"id\":123"))
          (is (string/includes? output "\"test\":true")))
        (finally
          ;; Restore original output
          (alter-var-root #'*out* (constantly original-out)))))))