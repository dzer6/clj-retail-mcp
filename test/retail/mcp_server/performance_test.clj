(ns retail.mcp-server.performance-test
  "Performance, concurrency, and load testing"
  (:require [clojure.test :refer [deftest testing is]]
            [retail.mcp-server.core :as core]
            [retail.mcp-server.tools :as tools]
            [retail.mcp-server.retail-client :as client]))

;; =============================================================================
;; Response Time and Throughput Tests
;; =============================================================================

(deftest test-request-response-time
  (testing "Request processing response time"
    ;; Test initialize request response time
    (let [start-time (System/nanoTime)
          result (core/handle-initialize {})
          end-time (System/nanoTime)
          duration-ms (/ (- end-time start-time) 1000000)]
      (is (contains? result :result))
      (is (< duration-ms 1000))) ; Should complete within 1 second

    ;; Test tools list response time
    (let [start-time (System/nanoTime)
          result (core/handle-list-tools {})
          end-time (System/nanoTime)
          duration-ms (/ (- end-time start-time) 1000000)]
      (is (contains? result :result))
      (is (< duration-ms 500))) ; Should complete within 500ms

    ;; Test tool call response time
    (let [start-time (System/nanoTime)
          result (core/handle-call-tool {:name "collections_get" :arguments {}})
          end-time (System/nanoTime)
          duration-ms (/ (- end-time start-time) 1000000)]
      (is (or (contains? result :result) (contains? result :error)))
      (is (< duration-ms 10000))))) ; Should complete within 10 seconds (includes API call with new shorter timeouts)

(deftest test-tool-handler-performance
  (testing "Individual tool handler performance"
    (doseq [tool (tools/all-tools)]
      (let [handler (:handler tool)
            start-time (System/nanoTime)]
        (try
          (handler {})
          (let [end-time (System/nanoTime)
                duration-ms (/ (- end-time start-time) 1000000)]
            ;; Each tool should complete within reasonable time
            (is (< duration-ms 12000))) ; 12 seconds max (includes potential API calls with new timeouts)
          (catch Exception _e
            ;; Performance test passes even if tool fails - we're measuring speed
            (let [end-time (System/nanoTime)
                  duration-ms (/ (- end-time start-time) 1000000)]
              (is (< duration-ms 1000)))))))) ; Error handling should be fast

;; =============================================================================
;; Concurrent Request Handling Tests
;; =============================================================================

  (deftest test-concurrent-request-handling
    (testing "Concurrent MCP request processing"
      (let [responses (atom [])
            request-count 10]

        (with-redefs [core/send-response (fn [id result error]
                                           (swap! responses conj {:id id :result result :error error :timestamp (System/nanoTime)}))]

        ;; Submit concurrent requests (simulated)
          (let [start-time (System/nanoTime)]
            (doseq [i (range request-count)]
              (future
                (core/handle-request {:id i :method "initialize" :params {}})))

          ;; Wait a bit for all requests to complete
            (Thread/sleep 2000)

            (let [end-time (System/nanoTime)
                  duration-ms (/ (- end-time start-time) 1000000)]
            ;; All requests should complete within reasonable time
              (is (< duration-ms 10000))
            ;; Should have processed most/all requests
              (is (>= (count @responses) (* request-count 0.8)))))))))

  (deftest test-concurrent-tool-execution
    (testing "Concurrent tool execution"
      (let [responses (atom [])
            tools-to-test ["collections_get" "orders_list" "admin_generate_api_key"]]

        (with-redefs [core/send-response (fn [id result error]
                                           (swap! responses conj {:id id :result result :error error}))]

        ;; Execute multiple tools concurrently
          (let [start-time (System/nanoTime)]
            (doseq [[i tool-name] (map-indexed vector tools-to-test)]
              (future
                (core/handle-request {:id i :method "tools/call"
                                      :params {:name tool-name :arguments {}}})))

          ;; Wait for completion
            (Thread/sleep 3000)

            (let [end-time (System/nanoTime)
                  duration-ms (/ (- end-time start-time) 1000000)]
            ;; Should complete within reasonable time
              (is (< duration-ms 15000))
            ;; Should have responses for most tools
              (is (>= (count @responses) 2))))))))

;; =============================================================================
;; Memory Usage and Resource Management Tests
;; =============================================================================

  (deftest test-memory-usage-under-load
    (testing "Memory usage under repeated requests"
      (let [initial-memory (.totalMemory (Runtime/getRuntime))
            responses (atom [])]

        (with-redefs [core/send-response (fn [id result error]
                                           (swap! responses conj {:id id}))]

        ;; Generate many requests to test memory usage
          (dotimes [i 100]
            (core/handle-request {:id i :method "initialize" :params {}})
            (core/handle-request {:id (+ i 1000) :method "tools/list" :params {}}))

        ;; Check memory usage hasn't grown excessively
          (let [current-memory (.totalMemory (Runtime/getRuntime))
                memory-growth (- current-memory initial-memory)]
          ;; Memory growth should be reasonable (less than 50MB)
            (is (< memory-growth (* 50 1024 1024)))

          ;; Should have processed all requests
            (is (>= (count @responses) 150)))))))

  (deftest test-resource-cleanup
    (testing "Resource cleanup and garbage collection behavior"
    ;; Generate temporary objects and verify they can be garbage collected
      (let [initial-free-memory (.freeMemory (Runtime/getRuntime))]

      ;; Create temporary load
        (dotimes [i 50]
          (let [temp-data (vec (range 1000))]
            (core/handle-initialize {:temp-data temp-data})))

      ;; Request garbage collection
        (System/gc)
        (Thread/sleep 100) ; Give GC time to run

        (let [final-free-memory (.freeMemory (Runtime/getRuntime))]
        ;; Memory should not have degraded significantly
          (is (> final-free-memory (* 0.5 initial-free-memory)))))))

;; =============================================================================
;; Scalability and Load Tests
;; =============================================================================

  (deftest test-high-frequency-requests
    (testing "High frequency request processing"
      (let [responses (atom [])
            request-count 50
            start-time (System/nanoTime)]

        (with-redefs [core/send-response (fn [id result error]
                                           (swap! responses conj {:id id :timestamp (System/nanoTime)}))]

        ;; Submit rapid-fire requests
          (dotimes [i request-count]
            (core/handle-request {:id i :method "tools/list" :params {}}))

          (let [end-time (System/nanoTime)
                duration-ms (/ (- end-time start-time) 1000000)]

          ;; Should handle high frequency requests efficiently
            (is (< duration-ms 5000)) ; Complete within 5 seconds
            (is (>= (count @responses) (* request-count 0.9))) ; Process 90%+ of requests

          ;; Calculate average response time
            (when (seq @responses)
              (let [response-times (map #(- (:timestamp %) start-time) @responses)
                    avg-response-time (/ (reduce + response-times) (count response-times))
                    avg-response-ms (/ avg-response-time 1000000)]
              ;; Average response time should be reasonable
                (is (< avg-response-ms 100)))))))) ; Less than 100ms average

    (deftest test-mixed-workload-performance
      (testing "Mixed workload performance"
        (let [responses (atom [])
              methods ["initialize" "tools/list" "resources/list" "prompts/list"]]

          (with-redefs [core/send-response (fn [id result error]
                                             (swap! responses conj {:method (if error "error" "success")}))]

        ;; Submit mixed workload
            (let [start-time (System/nanoTime)]
              (dotimes [i 20]
                (doseq [[j method] (map-indexed vector methods)]
                  (core/handle-request {:id (+ (* i 10) j) :method method :params {}})))

              (let [end-time (System/nanoTime)
                    duration-ms (/ (- end-time start-time) 1000000)]

            ;; Should handle mixed workload efficiently
                (is (< duration-ms 10000)) ; Complete within 10 seconds
                (is (>= (count @responses) 70)) ; Process most requests

            ;; Verify mix of successful responses
                (let [successful (count (filter #(= "success" (:method %)) @responses))]
                  (is (> successful 60)))))))))

;; =============================================================================
;; Benchmarking Tests
;; =============================================================================

    (deftest test-baseline-performance-benchmarks
      (testing "Baseline performance benchmarks"
    ;; Benchmark initialization
        (let [init-times (atom [])]
          (dotimes [i 10]
            (let [start-time (System/nanoTime)
                  _result (core/handle-initialize {})
                  end-time (System/nanoTime)
                  duration-ms (/ (- end-time start-time) 1000000)]
              (swap! init-times conj duration-ms)))

          (let [avg-init-time (/ (reduce + @init-times) (count @init-times))]
            (is (< avg-init-time 50)))) ; Average initialization under 50ms

    ;; Benchmark tool listing
        (let [list-times (atom [])]
          (dotimes [i 10]
            (let [start-time (System/nanoTime)
                  _result (core/handle-list-tools {})
                  end-time (System/nanoTime)
                  duration-ms (/ (- end-time start-time) 1000000)]
              (swap! list-times conj duration-ms)))

          (let [avg-list-time (/ (reduce + @list-times) (count @list-times))]
            (is (< avg-list-time 20)))))) ; Average tool listing under 20ms

    (deftest test-stress-test-limits
      (testing "Stress test system limits"
        (let [responses (atom [])
              stress-request-count 200]

          (with-redefs [core/send-response (fn [id result error]
                                             (swap! responses conj {:id id}))]

        ;; Apply stress load
            (let [start-time (System/nanoTime)]
              (dotimes [i stress-request-count]
                (when (< i 100)
                  (core/handle-request {:id i :method "initialize" :params {}}))
                (when (>= i 100)
                  (core/handle-request {:id i :method "tools/list" :params {}})))

              (let [end-time (System/nanoTime)
                    duration-ms (/ (- end-time start-time) 1000000)]

            ;; System should remain responsive under stress
                (is (< duration-ms 30000)) ; Complete within 30 seconds
                (is (>= (count @responses) (* stress-request-count 0.8))) ; Process 80%+ requests

            ;; System should remain stable
                (let [final-response-count (count @responses)]
                  (is (> final-response-count 0))))))))))) ; Should have processed some requests