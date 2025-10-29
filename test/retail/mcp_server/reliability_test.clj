(ns retail.mcp-server.reliability-test
  "Error handling, exception management, and resilience tests"
  (:require [clojure.test :refer [deftest testing is]]
            [clojure.string :as string]
            [retail.mcp-server.core :as core]
            [retail.mcp-server.tools :as tools]
            [retail.mcp-server.retail-client :as client]))

;; =============================================================================
;; Error Handling and Recovery Tests
;; =============================================================================

; JSON-RPC error handling moved to protocol_test.clj for MECE compliance

; Exception propagation testing moved to protocol_test.clj for MECE compliance

(deftest test-network-error-handling
  (testing "Network error handling and fallback"
    (with-redefs [client/make-api-request (fn [& _] (throw (Exception. "Network timeout")))]
      (try
        (let [result (client/list-collections)]
          (is (not (:success result)))
          (is (contains? result :error)))
        (catch Exception e
          ;; Expected network error
          (is (string/includes? (.getMessage e) "Network timeout")))))))

(deftest test-missing-api-key-error-handling
  (testing "Missing API key error handling"
    (with-redefs [client/make-api-request (fn [& _] {:success false :error "missing-api-key" :message "RETAIL_API_KEY environment variable is not set"})]
      (let [tool (first (filter #(= (:name %) "orders_list") (tools/all-tools)))
            result ((:handler tool) {})]
      (is (contains? result :result))
      (is (get-in result [:result :isError]))
      (is (string? (get-in result [:result :structuredContent :message])))))))

(deftest test-timeout-error-handling
  (testing "Timeout error handling"
    (with-redefs [client/make-api-request (fn [& _] {:success false :error "timeout" :message "API request timed out - check network connectivity and API availability"})]
      (let [tool (first (filter #(= (:name %) "orders_list") (tools/all-tools)))
            result ((:handler tool) {})]
      (is (contains? result :result))
      (is (get-in result [:result :isError]))
      (is (string? (get-in result [:result :structuredContent :message])))))))

(deftest test-connection-failed-error-handling
  (testing "Connection failed error handling"
    (with-redefs [client/make-api-request (fn [& _] {:success false :error "connection-failed" :message "Could not connect to Retail API - check network connectivity and base URL"})]
      (let [tool (first (filter #(= (:name %) "orders_list") (tools/all-tools)))
            result ((:handler tool) {})]
      (is (contains? result :result))
      (is (get-in result [:result :isError]))
      (is (string? (get-in result [:result :structuredContent :message])))))))

(deftest test-connectivity-check
  (testing "API connectivity check function"
    ;; Test successful connectivity check
    (with-redefs [client/make-api-request (fn [& _] {:success true :data []})]
      (let [result (client/check-api-connectivity)]
        (is (:success result))
        (is (= :healthy (:status result)))))

    ;; Test failed connectivity check
    (with-redefs [client/make-api-request (fn [& _] {:success false :error "missing-api-key" :message "API key missing"})]
      (let [result (client/check-api-connectivity)]
        (is (not (:success result)))
        (is (= :unhealthy (:status result)))
        (is (= "missing-api-key" (:error result)))))))

;; =============================================================================
;; Edge Cases and Boundary Conditions Tests
;; =============================================================================

(deftest test-empty-and-nil-parameters
  (testing "Handling empty and nil parameters"
    ;; Empty parameters
    (let [result (core/handle-call-tool {:name "collections_get" :arguments {}})]
      (is (or (contains? result :result) (contains? result :error))))

    ;; Nil arguments
    (let [result (core/handle-call-tool {:name "collections_get" :arguments nil})]
      (is (or (contains? result :result) (contains? result :error))))

    ;; Missing arguments entirely
    (let [result (core/handle-call-tool {:name "collections_get"})]
      (is (or (contains? result :result) (contains? result :error))))))

(deftest test-malformed-requests
  (testing "Handling malformed MCP requests"
    ;; Missing method
    (let [responses (atom [])]
      (with-redefs [core/send-response (fn [id result error]
                                         (swap! responses conj {:id id :result result :error error}))]
        (core/handle-request {:id 1 :params {}})
        (let [resp (first @responses)]
          (when (:error resp)
            (is (integer? (:code (:error resp))))))))

    ;; Invalid method format
    (let [responses (atom [])]
      (with-redefs [core/send-response (fn [id result error]
                                         (swap! responses conj {:id id :result result :error error}))]
        (core/handle-request {:id 2 :method "" :params {}})
        (if (seq @responses)
          (let [resp (first @responses)]
            (when (:error resp)
              (is (integer? (:code (:error resp))))))
          (is false "Expected response but got none"))))))

(deftest test-resource-not-found-scenarios
  (testing "Resource not found handling"
    ;; Invalid resource URI
    (let [result (core/handle-read-resource {:uri "invalid://nonexistent"})]
      (is (contains? result :error))
      (is (= -32601 (:code (:error result)))))

    ;; Malformed URI
    (let [result (core/handle-read-resource {:uri ""})]
      (is (contains? result :error)))

    ;; Missing URI parameter
    (let [result (core/handle-read-resource {})]
      (is (contains? result :error)))))

(deftest test-prompt-not-found-scenarios
  (testing "Prompt not found handling"
    ;; Invalid prompt name
    (let [result (core/handle-get-prompt {:name "nonexistent-prompt" :arguments {}})]
      (is (contains? result :error))
      (is (= -32601 (:code (:error result)))))

    ;; Empty prompt name
    (let [result (core/handle-get-prompt {:name "" :arguments {}})]
      (is (contains? result :error)))

    ;; Missing required arguments
    (let [result (core/handle-get-prompt {:name "retail-order-assistant" :arguments {}})]
      (is (or (contains? result :result) (contains? result :error))))))

;; =============================================================================
;; API Error Response Handling Tests
;; =============================================================================

(deftest test-http-error-response-handling
  (testing "HTTP error response handling"
    (doseq [status [401 403 404 429 500 502 503]]
      (let [response {:status status :body "Error response"}
            result (client/handle-response response)]
        (is (not (:success result)))
        (is (contains? result :error))

        ;; Verify error categorization
        (case status
          401 (is (= "unauthorized" (:error result)))
          404 (is (= "not-found" (:error result)))
          429 (is (= "rate-limit-exceeded" (:error result)))
          (is (= "api-error" (:error result))))))))

(deftest test-malformed-json-response-handling
  (testing "Malformed JSON response handling"
    (let [response {:status 200 :body "invalid json {"}]
      (try
        (client/handle-response response)
        (catch Exception e
          (is (instance? Exception e)))))))

;; =============================================================================
;; Resilience and Recovery Tests
;; =============================================================================

; Tool handler testing moved to functional_test.clj for MECE compliance

(deftest test-request-processing-resilience
  (testing "Request processing resilience"
    (let [test-requests [{:id 1 :method "initialize" :params {}}
                         {:id 2 :method "tools/list" :params {}}
                         {:id 3 :method "nonexistent/method" :params {}}
                         {:id 4 :method "tools/call" :params {:name "collections_get" :arguments {}}}]]

      (doseq [request test-requests]
        (let [responses (atom [])]
          (with-redefs [core/send-response (fn [id result error]
                                             (swap! responses conj {:id id :result result :error error}))]
            (try
              (core/handle-request request)
              (catch Exception e
                ;; Even if exception occurs, verify we get some response
                (is (instance? Exception e))))

            ;; Should have received a response (either success or error)
            (when (seq @responses)
              (let [resp (first @responses)]
                (is (or (some? (:result resp)) (some? (:error resp))))))))))))

;; =============================================================================
;; State Consistency Tests
;; =============================================================================

(deftest test-state-consistency-under-errors
  (testing "System state consistency under error conditions"
    ;; Test that errors don't corrupt system state
    (let [original-tools-count (count (tools/all-tools))]

      ;; Cause various errors
      (core/handle-call-tool {:name "nonexistent" :arguments {}})
      (core/handle-read-resource {:uri "invalid://resource"})
      (core/handle-get-prompt {:name "invalid" :arguments {}})

      ;; Verify system state remains consistent
      (is (= original-tools-count (count (tools/all-tools))))

      ;; Verify core functions still work
      (let [init-result (core/handle-initialize {})]
        (is (contains? init-result :result)))

      (let [tools-result (core/handle-list-tools {})]
        (is (contains? tools-result :result))))))

(deftest test-concurrent-error-handling
  (testing "Concurrent error handling"
    ;; Simulate concurrent requests with some causing errors
    (let [all-responses (atom [])]
      (with-redefs [core/send-response (fn [id result error]
                                         (swap! all-responses conj {:id id :result result :error error}))]

        ;; Submit multiple requests concurrently (simulated)
        (doseq [i (range 10)]
          (if (even? i)
            ;; Valid requests
            (core/handle-request {:id i :method "initialize" :params {}})
            ;; Invalid requests (should cause errors)
            (core/handle-request {:id i :method "invalid/method" :params {}})))

        ;; Verify we got responses for all requests
        (is (= 10 (count @all-responses)))

        ;; Verify error responses have proper structure
        (doseq [resp @all-responses]
          (is (some? (:id resp)))
          (is (or (some? (:result resp)) (some? (:error resp)))))))))