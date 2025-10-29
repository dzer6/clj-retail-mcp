(ns retail.mcp-server.tools-test
  (:require [clojure.test :refer [deftest testing is]]
            [retail.mcp-server.tools :as tools]))

(deftest test-all-tools
  (testing "All tools structure"
    (let [all-tools (tools/all-tools)]
      (is (= 14 (count all-tools)))
      (doseq [tool all-tools]
        (is (contains? tool :name))
        (is (contains? tool :description))
        (is (contains? tool :handler))
        (is (fn? (:handler tool)))))))

(deftest test-tool-by-name
  (testing "Tool lookup"
    (doseq [tool (tools/all-tools)]
      (let [found-tool (tools/tool-by-name (:name tool))]
        (is (= (:name tool) (:name found-tool)))))
    (is (nil? (tools/tool-by-name "nonexistent")))))

(deftest test-collections-tools
  (testing "Collections tools exist"
    (let [expected-names #{"collections_get" "collections_get_by_id" "collections_create" "collections_update"
                           "collections_products" "collections_add_products" "collections_remove_products"
                           "collections_modify_product" "collections_remove_all_products"}]
      (doseq [name expected-names]
        (is (some? (tools/tool-by-name name)))))))

(deftest test-orders-tools
  (testing "Orders tools exist"
    (let [expected-names #{"orders_list" "orders_get" "orders_create"}]
      (doseq [name expected-names]
        (is (some? (tools/tool-by-name name)))))))

(deftest test-other-tools
  (testing "Other tools exist"
    (let [expected-names #{"inventory_update" "admin_generate_api_key"}]
      (doseq [name expected-names]
        (is (some? (tools/tool-by-name name)))))))