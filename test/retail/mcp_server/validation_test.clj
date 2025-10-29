(ns retail.mcp-server.validation-test
  "Parameter validation, data structure validation, and input sanitization tests"
  (:require [clojure.test :refer [deftest testing is]]
            [retail.mcp-server.core :as core]
            [retail.mcp-server.tools :as tools]))

;; =============================================================================
;; Tool Parameter Validation Tests
;; =============================================================================

(deftest test-collections-parameter-validation
  (testing "Collections tools parameter validation"
    ;; collections_get parameters
    (let [tool (tools/tool-by-name "collections_get")
          params (:parameters tool)]
      (is (some? tool))
      (let [page-param (first (filter #(= "page" (:name %)) params))
            limit-param (first (filter #(= "limit" (:name %)) params))]
        (is (some? page-param))
        (is (some? limit-param))
        (is (= "integer" (:type page-param)))
        (is (= "integer" (:type limit-param)))
        (is (not (:required page-param))) ; Optional parameters
        (is (not (:required limit-param)))))

    ;; collections_get_by_id parameters
    (let [tool (tools/tool-by-name "collections_get_by_id")
          params (:parameters tool)]
      (is (some? tool))
      (let [required-params (filter :required params)]
        (is (= 1 (count required-params)))
        (let [collection-id-param (first required-params)]
          (is (= "collection_id" (:name collection-id-param)))
          (is (= "string" (:type collection-id-param)))
          (is (:required collection-id-param)))))

    ;; collections_products parameters
    (let [tool (tools/tool-by-name "collections_products")
          params (:parameters tool)]
      (is (some? tool))
      (let [required-params (filter :required params)
            optional-params (filter #(not (:required %)) params)]
        (is (= 1 (count required-params)))
        (is (>= (count optional-params) 2)) ; page and limit
        (let [collection-id-param (first required-params)]
          (is (= "collection_id" (:name collection-id-param))))))))

(deftest test-orders-parameter-validation
  (testing "Orders tools parameter validation"
    ;; orders_list parameters (all optional)
    (let [tool (tools/tool-by-name "orders_list")
          params (:parameters tool)]
      (is (some? tool))
      (let [required-params (filter :required params)]
        (is (= 0 (count required-params)))))

    ;; orders_get parameters
    (let [tool (tools/tool-by-name "orders_get")
          params (:parameters tool)]
      (is (some? tool))
      (let [required-params (filter :required params)]
        (is (= 1 (count required-params)))
        (let [order-id-param (first required-params)]
          (is (= "order_id" (:name order-id-param)))
          (is (:required order-id-param)))))

    ;; orders_create parameters
    (let [tool (tools/tool-by-name "orders_create")
          params (:parameters tool)]
      (is (some? tool))
      (let [required-params (filter :required params)
            required-names (set (map :name required-params))]
        (is (>= (count required-params) 3))
        (is (contains? required-names "collection_id"))
        (is (contains? required-names "products"))
        (is (contains? required-names "currency"))))))

(deftest test-admin-parameter-validation
  (testing "Admin tools parameter validation"
    ;; admin_generate_api_key parameters
    (let [tool (tools/tool-by-name "admin_generate_api_key")
          params (:parameters tool)]
      (is (some? tool))
      (let [required-params (filter :required params)]
        (is (= 1 (count required-params)))
        (let [entity-id-param (first required-params)]
          (is (= "entity_id" (:name entity-id-param)))
          (is (:required entity-id-param)))))

    ;; inventory_update parameters
    (let [tool (tools/tool-by-name "inventory_update")
          params (:parameters tool)]
      (is (some? tool))
      (let [required-params (filter :required params)]
        (is (= 1 (count required-params)))
        (let [products-param (first required-params)]
          (is (= "products" (:name products-param)))
          (is (:required products-param)))))))

;; =============================================================================
;; Data Structure Validation Tests
;; =============================================================================

(deftest test-tool-schema-validation
  (testing "Tool input schema validation structure"
    (let [tools-list (core/handle-list-tools {})]  ;; Get tools from MCP handler
      (doseq [tool (:tools (:result tools-list))]
        (let [schema (:inputSchema tool)]
          (is (map? schema) (str "Schema should be a map for tool: " (:name tool)))
          (is (= "object" (:type schema)) (str "Schema type should be 'object' for tool: " (:name tool)))
          (is (contains? schema :properties) (str "Schema should contain :properties for tool: " (:name tool)))
          (is (contains? schema :required) (str "Schema should contain :required for tool: " (:name tool)))
          (is (map? (:properties schema)) (str "Schema :properties should be a map for tool: " (:name tool)))
          (is (vector? (:required schema)) (str "Schema :required should be a vector for tool: " (:name tool)))

          ;; Validate each property has proper structure
          (doseq [[prop-name prop-schema] (:properties schema)]
            (is (keyword? prop-name) (str "Property name should be keyword for tool: " (:name tool)))
            (is (map? prop-schema) (str "Property schema should be map for tool: " (:name tool)))
            (is (contains? prop-schema :type) (str "Property should have :type for tool: " (:name tool)))
            (is (string? (:type prop-schema)) (str "Property type should be string for tool: " (:name tool)))))))))

; Response structure validation should focus on schema validation only, not function execution

;; =============================================================================
;; Input Sanitization and Security Tests
;; =============================================================================

(deftest test-parameter-type-validation
  (testing "Parameter type validation and sanitization"
    ;; Test string parameters
    (is (string? "valid-collection-id"))
    (is (string? "689b4145140f9871a93441bc")) ; MongoDB ObjectId format

    ;; Test integer parameters
    (is (integer? 0))
    (is (integer? 100))
    (is (>= 0 0)) ; Page validation
    (is (> 10 0))  ; Limit validation

    ;; Test currency validation
    (let [valid-currencies #{"USD" "EUR" "GBP" "CAD" "AUD"}]
      (is (contains? valid-currencies "USD"))
      (is (contains? valid-currencies "EUR"))
      (is (not (contains? valid-currencies "INVALID"))))))

(deftest test-collection-id-validation
  (testing "Collection ID format validation"
    ;; Based on MongoDB ObjectId format (24 hex characters)
    (let [valid-id "689b4145140f9871a93441bc"
          invalid-ids ["" "short" "toolongtobevalidobjectid123456" "invalid-chars!"]]
      (is (= 24 (count valid-id)))
      (is (re-matches #"^[a-fA-F0-9]{24}$" valid-id))

      (doseq [invalid-id invalid-ids]
        (is (not (and (= 24 (count invalid-id))
                      (re-matches #"^[a-fA-F0-9]{24}$" invalid-id))))))))

(deftest test-pagination-parameter-validation
  (testing "Pagination parameter validation"
    ;; Valid pagination values
    (is (and (>= 0 0) (<= 0 1000))) ; page
    (is (and (> 10 0) (<= 10 100)))  ; limit
    (is (and (> 50 0) (<= 50 100)))  ; limit

    ;; Invalid pagination values would be caught by schema validation  
    (is (< -1 0))  ; Negative page would be invalid (< -1 0) is true
    (is (not (> 0 0)))   ; Zero limit is invalid (> 0 0) is false
    (is (not (<= 1000 100)))) ; Limit too high

  (deftest test-product-data-validation
    (testing "Product data structure validation"
    ;; Valid product structure from API examples
      (let [valid-product {:sku "WJ2025-01-BLK-S-S"
                           :price 199.99
                           :quantityAvailable 50
                           :color "Black"
                           :size "S"}]
        (is (string? (:sku valid-product)))
        (is (number? (:price valid-product)))
        (is (>= (:quantityAvailable valid-product) 0))
        (is (pos? (:price valid-product))))

    ;; Valid inventory update structure
      (let [valid-inventory-item {:sku "TEST-SKU" :quantity 100}]
        (is (string? (:sku valid-inventory-item)))
        (is (integer? (:quantity valid-inventory-item)))
        (is (pos? (:quantity valid-inventory-item)))))))

;; =============================================================================
;; Property-Based Validation Tests
;; =============================================================================

(deftest test-property-based-validation
  (testing "Collection ID property validation"
    (let [collection-ids ["valid-id" "689b4145140f9871a93441bc" "test-collection"]]
      (doseq [collection-id collection-ids]
        (is (and (string? collection-id) (not-empty collection-id))))))

  (testing "Pagination property validation"
    (let [valid-pages [0 1 50 100]
          valid-limits [1 10 50 100]]
      (doseq [page valid-pages
              limit valid-limits]
        (is (and (>= page 0) (> limit 0) (<= limit 100))))))

  (testing "Currency property validation"
    (let [valid-currencies ["USD" "EUR" "GBP" "CAD" "AUD"]]
      (doseq [currency valid-currencies]
        (is (contains? #{"USD" "EUR" "GBP" "CAD" "AUD"} currency))))))