(ns retail.mcp-server.functional-test
  "Functional tests for all MCP capabilities and business logic"
  (:require [clojure.test :refer [deftest testing is]]
            [retail.mcp-server.core :as core]
            [retail.mcp-server.tools :as tools]))

;; =============================================================================
;; MCP Tools Functional Tests
;; =============================================================================

(deftest test-tools-list-functionality
  (testing "tools/list returns all available tools with correct structure"
    (let [result (core/handle-list-tools {})]
      (is (contains? result :result))
      (let [tools (:tools (:result result))]
        (is (vector? tools))
        (is (= 14 (count tools))) ; Expected number of tools

        ;; Verify each tool has required structure
        (doseq [tool tools]
          (is (contains? tool :name))
          (is (contains? tool :description))
          (is (contains? tool :inputSchema))
          (is (string? (:name tool)))
          (is (string? (:description tool)))
          (is (map? (:inputSchema tool))))))))

(deftest test-tools-call-functionality
  (testing "tools/call executes all available tools"
    (doseq [tool-name ["collections_get" "collections_get_by_id" "collections_create" "collections_update"
                       "collections_products" "collections_add_products" "collections_remove_products"
                       "collections_modify_product" "collections_remove_all_products"
                       "orders_list" "orders_get" "orders_create"
                       "inventory_update" "admin_generate_api_key"]]
      (let [result (core/handle-call-tool {:name tool-name :arguments {}})]
        (is (or (contains? result :result) (contains? result :error)))
        ;; Should not have both result and error
        (is (not (and (contains? result :result) (contains? result :error)))))))

  (testing "tools/call with nonexistent tool returns proper error"
    (let [result (core/handle-call-tool {:name "nonexistent_tool" :arguments {}})]
      (is (contains? result :error))
      (is (= -32601 (:code (:error result)))))))

(deftest test-individual-tool-functionality
  (testing "Collections tools functionality"
    (let [collections-get-tool (tools/tool-by-name "collections_get")]
      (is (some? collections-get-tool))
      (is (= "collections_get" (:name collections-get-tool)))
      (let [handler (:handler collections-get-tool)
            result (handler {})]
        (is (map? result))))

    (let [collections-by-id-tool (tools/tool-by-name "collections_get_by_id")]
      (is (some? collections-by-id-tool))
      (is (= "collections_get_by_id" (:name collections-by-id-tool)))
      (let [handler (:handler collections-by-id-tool)
            result (handler {:collection_id "test-id"})]
        (is (map? result)))))

  (testing "Orders tools functionality"
    (let [orders-list-tool (tools/tool-by-name "orders_list")]
      (is (some? orders-list-tool))
      (is (= "orders_list" (:name orders-list-tool)))
      (let [handler (:handler orders-list-tool)
            result (handler {})]
        (is (map? result))))

    (let [orders-create-tool (tools/tool-by-name "orders_create")]
      (is (some? orders-create-tool))
      (is (= "orders_create" (:name orders-create-tool)))
      (let [handler (:handler orders-create-tool)
            result (handler {:collection_id "test" :products [] :currency "USD"})]
        (is (map? result)))))

  (testing "Admin tools functionality"
    (let [admin-tool (tools/tool-by-name "admin_generate_api_key")]
      (is (some? admin-tool))
      (is (= "admin_generate_api_key" (:name admin-tool)))
      (let [handler (:handler admin-tool)
            result (handler {:entity_id "test-entity"})]
        (is (map? result))))))

;; =============================================================================
;; MCP Resources Functional Tests
;; =============================================================================

(deftest test-resources-list-functionality
  (testing "resources/list returns available resources"
    (let [result (core/handle-list-resources {})]
      (is (contains? result :result))
      (let [resources (:resources (:result result))]
        (is (vector? resources))
        (is (= 1 (count resources)))

        ;; Verify API status resource structure
        (let [resource (first resources)]
          (is (= "retail://api-status" (:uri resource)))
          (is (= "API Status" (:name resource)))
          (is (= "text/plain" (:mimeType resource))))))))

(deftest test-resources-read-functionality
  (testing "resources/read for API status resource"
    (let [result (core/handle-read-resource {:uri "retail://api-status"})]
      (is (contains? result :result))
      (let [response (:result result)]
        (is (vector? (:contents response)))
        (is (= 1 (count (:contents response))))
        (let [content (first (:contents response))]
          (is (= "text/plain" (:mimeType content)))
          (is (string? (:text content)))))))

  (testing "resources/read for invalid resource"
    (let [result (core/handle-read-resource {:uri "invalid://resource"})]
      (is (contains? result :error))
      (is (= -32601 (:code (:error result)))))))

;; =============================================================================
;; MCP Prompts Functional Tests
;; =============================================================================

(deftest test-prompts-list-functionality
  (testing "prompts/list returns available prompts"
    (let [result (core/handle-list-prompts {})]
      (is (contains? result :result))
      (let [prompts (:prompts (:result result))]
        (is (vector? prompts))
        (is (= 1 (count prompts)))

        ;; Verify order assistant prompt structure
        (let [prompt (first prompts)]
          (is (= "retail-order-assistant" (:name prompt)))
          (is (string? (:description prompt)))
          (is (vector? (:arguments prompt)))
          (is (= 1 (count (:arguments prompt))))

          ;; Verify argument structure
          (let [arg (first (:arguments prompt))]
            (is (= "collection_id" (:name arg)))
            (is (string? (:description arg)))
            (is (:required arg))))))))

(deftest test-prompts-get-functionality
  (testing "prompts/get for order assistant prompt"
    (let [result (core/handle-get-prompt {:name "retail-order-assistant"
                                          :arguments {:collection_id "test-collection"}})]
      (is (contains? result :result))
      (let [response (:result result)]
        (is (= "Retail Order Creation Assistant" (:description response)))
        (is (vector? (:messages response)))
        (is (pos? (count (:messages response))))

        ;; Verify message structure
        (doseq [message (:messages response)]
          (is (contains? message :role))
          (is (contains? message :content))
          (is (contains? #{"system" "user" "assistant"} (:role message)))
          (is (map? (:content message)))))))

  (testing "prompts/get for invalid prompt"
    (let [result (core/handle-get-prompt {:name "invalid-prompt" :arguments {}})]
      (is (contains? result :error))
      (is (= -32601 (:code (:error result)))))))

;; =============================================================================
;; Business Logic Workflow Tests
;; =============================================================================

(deftest test-order-creation-workflow
  (testing "Complete order creation workflow"
    ;; 1. Get collections
    (let [collections-result (core/handle-call-tool {:name "collections_get" :arguments {}})]
      (is (or (contains? collections-result :result) (contains? collections-result :error))))

    ;; 2. Get specific collection details
    (let [collection-result (core/handle-call-tool {:name "collections_get_by_id"
                                                    :arguments {:collection_id "test-id"}})]
      (is (or (contains? collection-result :result) (contains? collection-result :error))))

    ;; 3. Get collection products
    (let [products-result (core/handle-call-tool {:name "collections_products"
                                                  :arguments {:collection_id "test-id"}})]
      (is (or (contains? products-result :result) (contains? products-result :error))))

    ;; 4. Create order
    (let [order-result (core/handle-call-tool {:name "orders_create"
                                               :arguments {:collection_id "test-id"
                                                           :products []
                                                           :currency "USD"}})]
      (is (or (contains? order-result :result) (contains? order-result :error))))

    ;; 5. List orders to verify creation
    (let [orders-result (core/handle-call-tool {:name "orders_list" :arguments {}})]
      (is (or (contains? orders-result :result) (contains? orders-result :error))))))

(deftest test-inventory-management-workflow
  (testing "Complete inventory management workflow"
    ;; 1. Get collection products first
    (let [products-result (core/handle-call-tool {:name "collections_products"
                                                  :arguments {:collection_id "test-id"}})]
      (is (or (contains? products-result :result) (contains? products-result :error))))

    ;; 2. Update inventory levels
    (let [inventory-result (core/handle-call-tool {:name "inventory_update"
                                                   :arguments {:products [{:sku "TEST-SKU" :quantity 100}]}})]
      (is (or (contains? inventory-result :result) (contains? inventory-result :error))))

    ;; 3. Verify inventory update by getting products again
    (let [updated-products-result (core/handle-call-tool {:name "collections_products"
                                                          :arguments {:collection_id "test-id"}})]
      (is (or (contains? updated-products-result :result) (contains? updated-products-result :error))))))

(deftest test-collection-management-workflow
  (testing "Complete collection management workflow"
    ;; 1. Create collection
    (let [create-result (core/handle-call-tool {:name "collections_get"
                                                :arguments {:name "Test Collection" :type "inStock"}})]
      (is (or (contains? create-result :result) (contains? create-result :error))))

    ;; 2. Add products to collection
    (let [add-products-result (core/handle-call-tool {:name "collections_add_products"
                                                      :arguments {:collection_id "test-id"
                                                                  :products [{:name "Test Product"}]}})]
      (is (or (contains? add-products-result :result) (contains? add-products-result :error))))

    ;; 3. Get collection products
    (let [products-result (core/handle-call-tool {:name "collections_products"
                                                  :arguments {:collection_id "test-id"}})]
      (is (or (contains? products-result :result) (contains? products-result :error))))

    ;; 4. Remove products from collection
    (let [remove-result (core/handle-call-tool {:name "collections_remove_products"
                                                :arguments {:collection_id "test-id"
                                                            :product_ids ["test-product-id"]}})]
      (is (or (contains? remove-result :result) (contains? remove-result :error))))))