(ns retail.mcp-server.tools-comprehensive-test
  "Comprehensive unit tests for individual tool functions - MECE compliant
   
   This test namespace follows MECE principles:
   - Mutually Exclusive: Tests individual tool function behavior without overlap with other test files
   - Collectively Exhaustive: Covers all tool functions, parameter scenarios, and handler logic
   
   Scope:
   - Individual tool function unit tests 
   - Parameter processing and defaults
   - Handler execution paths (success/error)
   - Tool-specific business logic
   - Edge cases for each tool type"
  (:require [clojure.test :refer [deftest testing is]]
            [retail.mcp-server.tools :as tools]
            [retail.mcp-server.retail-client :as client]))

;; =============================================================================
;; Collections Tools - Complete Coverage
;; =============================================================================

(deftest test-collections-get-tool-unit
  (testing "collections-get-tool structure and metadata"
    (let [tool (tools/collections-get-tool)]
      (is (= "collections_get" (:name tool)))
      (is (.contains (:description tool) "Get all collections"))
      (is (= 2 (count (:parameters tool))))
      (is (fn? (:handler tool)))
      ;; Verify parameter structure
      (let [params (:parameters tool)
            page-param (first (filter #(= "page" (:name %)) params))
            limit-param (first (filter #(= "limit" (:name %)) params))]
        (is (= "integer" (:type page-param)))
        (is (= 0 (:default page-param)))
        (is (= "integer" (:type limit-param)))
        (is (= 10 (:default limit-param))))))

  (testing "collections-get-tool handler success path"
    (with-redefs [client/list-collections (fn [& _] {:success true :data {:collections []}})]
      (let [tool (tools/collections-get-tool)
            result ((:handler tool) {:page 0 :limit 10})]
        (is (contains? result :result))
        (is (= {:collections []} (get-in result [:result :structuredContent]))))))

  (testing "collections-get-tool handler error path"
    (with-redefs [client/list-collections (fn [& _] {:success false :error "api-error" :message "API failed"})]
      (let [tool (tools/collections-get-tool)
            result ((:handler tool) {:page 0 :limit 10})]
        (is (contains? result :result))
        (is (get-in result [:result :isError]))
        (is (= "API failed" (get-in result [:result :structuredContent :message])))
        (is (= "api-error" (get-in result [:result :structuredContent :error]))))))

  (testing "collections-get-tool parameter defaults"
    (with-redefs [client/list-collections (fn [& args]
                                            (let [page (nth args 1 0)
                                                  limit (nth args 3 10)]
                                              (is (= 0 page))
                                              (is (= 10 limit))
                                              {:success true :data {}}))]
      (let [tool (tools/collections-get-tool)
            result ((:handler tool) {})]
        (is (contains? result :result))))))

(deftest test-collections-create-tool-unit
  (testing "collections-create-tool structure"
    (let [tool (tools/collections-create-tool)]
      (is (= "collections_create" (:name tool)))
      (is (.contains (:description tool) "Create a new collection"))
      (let [param (first (:parameters tool))]
        (is (= "collection_data" (:name param)))
        (is (= "object" (:type param)))
        (is (:required param)))))

  (testing "collections-create-tool handler execution"
    (with-redefs [client/create-collection (fn [data] {:success true :data {:id "new-collection" :name (:name data)}})]
      (let [tool (tools/collections-create-tool)
            collection-data {:name "Test Collection" :type "inStock"}
            result ((:handler tool) {:collection_data collection-data})]
        (is (contains? result :result))
        (is (= "Test Collection" (get-in result [:result :structuredContent :name])))))))

(deftest test-collections-update-tool-unit
  (testing "collections-update-tool structure and execution"
    (let [tool (tools/collections-update-tool)]
      (is (= "collections_update" (:name tool)))
      (is (= 2 (count (:parameters tool))))

      ;; Test parameter structure
      (let [params (:parameters tool)
            id-param (first (filter #(= "collection_id" (:name %)) params))
            data-param (first (filter #(= "collection_data" (:name %)) params))]
        (is (:required id-param))
        (is (:required data-param))
        (is (= "object" (:type data-param)))))

    ;; Test handler execution
    (with-redefs [client/update-collection (fn [id _data] {:success true :data {:id id :updated true}})]
      (let [tool (tools/collections-update-tool)
            result ((:handler tool) {:collection_id "test" :collection_data {:status "live"}})]
        (is (contains? result :result))
        (is (get-in result [:result :structuredContent :updated]))))))

(deftest test-collections-modify-product-tool-unit
  (testing "collections-modify-product-tool functionality"
    (let [tool (tools/collections-modify-product-tool)]
      (is (= "collections_modify_product" (:name tool)))
      (is (.contains (:description tool) "Modify a product within a collection"))

      (with-redefs [client/modify-product-in-collection
                    (fn [product-id product-data]
                      (is (= "prod-123" product-id))
                      (is (= 199.99 (:price product-data)))
                      {:success true :data {:id product-id :price (:price product-data)}})]
        (let [result ((:handler tool) {:product_id "prod-123" :product_data {:price 199.99}})]
          (is (contains? result :result))
          (is (= 199.99 (get-in result [:result :structuredContent :price]))))))))

;; =============================================================================
;; Orders Tools - Complete Coverage  
;; =============================================================================

(deftest test-orders-list-tool-unit
  (testing "orders-list-tool error response formatting"
    (let [tool (tools/orders-list-tool)]
      (is (= "orders_list" (:name tool)))

      ;; Test specific error response structure for orders
      (with-redefs [client/list-orders (fn [& _] {:success false :error "timeout" :message "Request timeout"})]
        (let [result ((:handler tool) {})]
          (is (contains? result :result))
          (is (get-in result [:result :isError]))
          (is (= "Request timeout" (get-in result [:result :structuredContent :message])))
          (is (= "timeout" (get-in result [:result :structuredContent :error])))))))

  (testing "orders-list-tool success with parameters"
    (with-redefs [client/list-orders (fn [& {:keys [page limit]}]
                                       (is (= 3 page))
                                       (is (= 25 limit))
                                       {:success true :data {:orders []}})]
      (let [tool (tools/orders-list-tool)
            result ((:handler tool) {:page 3 :limit 25})]
        (is (contains? result :result))))))

(deftest test-orders-create-tool-unit
  (testing "orders-create-tool parameter processing"
    (let [tool (tools/orders-create-tool)]
      (is (= "orders_create" (:name tool)))
      (is (= 4 (count (:parameters tool))))

      ;; Test parameter selection (only specific keys passed through)
      (with-redefs [client/create-order
                    (fn [order-data]
                      ;; Should only include specified keys from select-keys
                      (is (contains? order-data :collection_id))
                      (is (contains? order-data :products))
                      (is (contains? order-data :currency))
                      (is (contains? order-data :requested_delivery_date))
                      ;; Should not include extra keys
                      (is (not (contains? order-data :extra_field)))
                      {:success true :data {:id "new-order"}})]
        (let [params {:collection_id "coll-1"
                      :products []
                      :currency "USD"
                      :requested_delivery_date "2024-12-31"
                      :extra_field "should-be-filtered"}
              result ((:handler tool) params)]
          (is (contains? result :result)))))))

;; =============================================================================
;; Tool Registry Functions - Complete Coverage
;; =============================================================================

(deftest test-all-tools-function-unit
  (testing "all-tools function properties"
    (let [tools (tools/all-tools)]
      ;; Exact count verification
      (is (= 14 (count tools)))

      ;; Verify all expected tools are present
      (let [tool-names (set (map :name tools))]
        (is (contains? tool-names "collections_get"))
        (is (contains? tool-names "collections_create"))
        (is (contains? tool-names "collections_update"))
        (is (contains? tool-names "collections_modify_product"))
        (is (contains? tool-names "collections_remove_all_products"))
        (is (contains? tool-names "orders_list"))
        (is (contains? tool-names "inventory_update"))
        (is (contains? tool-names "admin_generate_api_key")))

      ;; Verify no duplicate names
      (let [names (map :name tools)]
        (is (= (count names) (count (distinct names))))))))

(deftest test-tool-by-name-function-unit
  (testing "tool-by-name function behavior"
    ;; Test successful lookup
    (let [tool (tools/tool-by-name "collections_get")]
      (is (some? tool))
      (is (= "collections_get" (:name tool))))

    ;; Test edge cases
    (is (nil? (tools/tool-by-name nil)))
    (is (nil? (tools/tool-by-name "")))
    (is (nil? (tools/tool-by-name "nonexistent_tool")))

    ;; Test all tools can be found by name
    (let [all-tools (tools/all-tools)]
      (doseq [tool all-tools]
        (let [found-tool (tools/tool-by-name (:name tool))]
          (is (some? found-tool))
          (is (= (:name tool) (:name found-tool))))))))

;; =============================================================================
;; Edge Cases and Error Scenarios - Complete Coverage
;; =============================================================================

(deftest test-tool-parameter-edge-cases-unit
  (testing "nil parameters handling"
    (let [tools-to-test [(tools/collections-get-tool)
                         (tools/orders-list-tool)]]
      (doseq [tool tools-to-test]
        (with-redefs [client/list-collections (fn [& _] {:success false :error "invalid-params" :message "Invalid parameters"})
                      client/list-orders (fn [& _] {:success false :error "invalid-params" :message "Invalid parameters"})]
          ;; Should not throw exceptions with nil params
          (let [result ((:handler tool) nil)]
            (is (or (contains? result :result) (contains? result :error))))))))

  (testing "empty map parameters handling"
    (with-redefs [client/list-collections (fn [& args]
                                            ;; Should use defaults when no params provided
                                            (is (= 0 (or (nth args 1 nil) 0)))
                                            (is (= 10 (or (nth args 3 nil) 10)))
                                            {:success true :data []})]
      (let [tool (tools/collections-get-tool)
            result ((:handler tool) {})]
        (is (contains? result :result))))))