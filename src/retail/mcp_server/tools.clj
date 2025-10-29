(ns retail.mcp-server.tools
  "MCP tools for Retail API operations"
  (:require [retail.mcp-server.retail-client :as client]
            [clojure.tools.logging :as log]
            [clojure.pprint]))

;; Collections Tools
(defn collections-get-tool []
  {:name "collections_get"
   :description "Get all collections with pagination"
   :parameters [{:name "page"
                 :type "integer"
                 :description "Page number (zero-based)"
                 :default 0}
                {:name "limit"
                 :type "integer"
                 :description "Number of items per page"
                 :default 10}]
   :handler (fn [params]
              (let [{:keys [page limit]} params]
                (log/debug "COLLECTIONS-GET: Starting with params: %s" params)
                (let [result (client/list-collections
                              :page (or page 0)
                              :limit (or limit 10))]
                  (log/debug "COLLECTIONS-GET: API result: success=%s error=%s" (:success result) (:error result))
                  (if (:success result)
                    (do
                      (log/debug "COLLECTIONS-GET: Returning %d items" (count (:items (:data result))))
                      {:result {:content [{:type "text" 
                                          :text (str "Retrieved " (count (:items (:data result))) " collections")}]
                               :isError false
                               :structuredContent (:data result)}})
                    (do
                      (log/warn "COLLECTIONS-GET: Failed with error: %s" (:message result))
                      {:result {:content [{:type "text" 
                                          :text (str "Error: " (:message result))}]
                               :isError true
                               :structuredContent {:error (:error result)
                                                  :message (:message result)
                                                  :status (:status result)}}})))))})

(defn collections-get-by-id-tool []
  {:name "collections_get_by_id"
   :description "Get a collection by ID"
   :parameters [{:name "collection_id"
                 :type "string"
                 :description "Collection ID (must be valid 24-character MongoDB ObjectId)"
                 :required true}]
   :handler (fn [params]
              (let [{:keys [collection_id]} params
                    result (client/get-collection collection_id)]
                (if (:success result)
                  {:result {:content [{:type "text" 
                                      :text "Operation completed successfully"}]
                           :isError false
                           :structuredContent (:data result)}}
                  {:result {:content [{:type "text" 
                                      :text (str "Error: " (:message result))}]
                           :isError true
                           :structuredContent {:error (:error result)
                                              :message (:message result)
                                              :status (:status result)}}})))})

(defn collections-products-tool []
  {:name "collections_products"
   :description "Get products in a collection"
   :parameters [{:name "collection_id"
                 :type "string"
                 :description "Collection ID"
                 :required true}
                {:name "page"
                 :type "integer"
                 :description "Page number (zero-based)"
                 :default 0}
                {:name "limit"
                 :type "integer"
                 :description "Number of items per page"
                 :default 10}]
   :handler (fn [params]
              (let [{:keys [collection_id page limit]} params
                    result (client/list-collection-products
                            collection_id
                            :page (or page 0)
                            :limit (or limit 10))]
                (if (:success result)
                  {:result {:content [{:type "text" 
                                      :text "Operation completed successfully"}]
                           :isError false
                           :structuredContent (:data result)}}
                  {:result {:content [{:type "text" 
                                      :text (str "Error: " (:message result))}]
                           :isError true
                           :structuredContent {:error (:error result)
                                              :message (:message result)
                                              :status (:status result)}}})))})

(defn collections-add-products-tool []
  {:name "collections_add_products"
   :description "Add products to a collection"
   :parameters [{:name "collection_id"
                 :type "string"
                 :description "Collection ID"
                 :required true}
                {:name "products"
                 :type "array"
                 :description "Array of products to add to the collection"
                 :required true}]
   :handler (fn [params]
              (let [{:keys [collection_id products]} params
                    products-data {:products products}
                    result (client/add-products-to-collection collection_id products-data)]
                (if (:success result)
                  {:result {:content [{:type "text" 
                                      :text "Operation completed successfully"}]
                           :isError false
                           :structuredContent (:data result)}}
                  {:result {:content [{:type "text" 
                                      :text (str "Error: " (:message result))}]
                           :isError true
                           :structuredContent {:error (:error result)
                                              :message (:message result)
                                              :status (:status result)}}})))})

(defn collections-remove-products-tool []
  {:name "collections_remove_products"
   :description "Remove products from a collection"
   :parameters [{:name "collection_id"
                 :type "string"
                 :description "Collection ID"
                 :required true}
                {:name "product_ids"
                 :type "array"
                 :description "Array of product IDs to remove from the collection"
                 :required true}]
   :handler (fn [params]
              (let [{:keys [collection_id product_ids]} params
                    result (client/remove-products-from-collection collection_id product_ids)]
                (if (:success result)
                  {:result {:content [{:type "text" 
                                      :text "Operation completed successfully"}]
                           :isError false
                           :structuredContent (:data result)}}
                  {:result {:content [{:type "text" 
                                      :text (str "Error: " (:message result))}]
                           :isError true
                           :structuredContent {:error (:error result)
                                              :message (:message result)
                                              :status (:status result)}}})))})

(defn collections-create-tool []
  {:name "collections_create"
   :description "Create a new collection"
   :parameters [{:name "collection_data"
                 :type "object"
                 :description "Collection data including name (required), type (inStock/preOrder/custom), description, dates, etc."
                 :required true}]
   :handler (fn [params]
              (let [{:keys [collection_data]} params
                    result (client/create-collection collection_data)]
                (if (:success result)
                  {:result {:content [{:type "text"
                                      :text "Operation completed successfully"}]
                           :isError false
                           :structuredContent (:data result)}}
                  {:result {:content [{:type "text"
                                      :text (str "Error: " (:message result))}]
                           :isError true
                           :structuredContent {:error (:error result)
                                              :message (:message result)
                                              :status (:status result)}}})))})

(defn collections-update-tool []
  {:name "collections_update"
   :description "Update a collection"
   :parameters [{:name "collection_id"
                 :type "string"
                 :description "Collection ID"
                 :required true}
                {:name "collection_data"
                 :type "object"
                 :description "Updated collection data"
                 :required true}]
   :handler (fn [params]
              (let [{:keys [collection_id collection_data]} params
                    result (client/update-collection collection_id collection_data)]
                (if (:success result)
                  {:result {:content [{:type "text" 
                                      :text "Operation completed successfully"}]
                           :isError false
                           :structuredContent (:data result)}}
                  {:result {:content [{:type "text" 
                                      :text (str "Error: " (:message result))}]
                           :isError true
                           :structuredContent {:error (:error result)
                                              :message (:message result)
                                              :status (:status result)}}})))})

(defn collections-modify-product-tool []
  {:name "collections_modify_product"
   :description "Modify a product within a collection"
   :parameters [{:name "product_id"
                 :type "string"
                 :description "The ID of the product to modify (must be valid 24-character MongoDB ObjectId)"
                 :required true}
                {:name "product_data"
                 :type "object"
                 :description "Updated product data"
                 :required true}]
   :handler (fn [params]
              (let [{:keys [product_id product_data]} params]
                ;; Validate ObjectId format for product_id
                (when-not (re-matches #"^[0-9a-fA-F]{24}$" product_id)
                  (log/warn "MODIFY-PRODUCT: Invalid product_id format: %s (expected 24-char hex ObjectId)" product_id))
                (let [result (client/modify-product-in-collection product_id product_data)]
                  (if (:success result)
                    {:result {:content [{:type "text" 
                                        :text "Operation completed successfully"}]
                             :isError false
                             :structuredContent (:data result)}}
                    {:result {:content [{:type "text" 
                                        :text (str "Error: " (:message result))}]
                             :isError true
                             :structuredContent {:error (:error result)
                                                :message (:message result)
                                                :status (:status result)}}}))))})

(defn collections-remove-all-products-tool []
  {:name "collections_remove_all_products"
   :description "Remove all products from a collection"
   :parameters [{:name "collection_id"
                 :type "string"
                 :description "The ID of the collection from which to remove all products"
                 :required true}]
   :handler (fn [params]
              (let [{:keys [collection_id]} params
                    result (client/remove-all-products-from-collection collection_id)]
                (if (:success result)
                  {:result {:content [{:type "text" 
                                      :text "Operation completed successfully"}]
                           :isError false
                           :structuredContent (:data result)}}
                  {:result {:content [{:type "text" 
                                      :text (str "Error: " (:message result))}]
                           :isError true
                           :structuredContent {:error (:error result)
                                              :message (:message result)
                                              :status (:status result)}}})))})

;; Orders Tools
(defn orders-list-tool []
  {:name "orders_list"
   :description "Get all orders with pagination"
   :parameters [{:name "page"
                 :type "integer"
                 :description "Page number (zero-based)"
                 :default 0}
                {:name "limit"
                 :type "integer"
                 :description "Number of items per page"
                 :default 10}]
   :handler (fn [params]
              (log/info "ORDERS-LIST: Starting with params: %s" params)
              (let [{:keys [page limit]} params]
                (log/info "ORDERS-LIST: Calling client/list-orders with page=%s limit=%s" (or page 0) (or limit 10))
                (let [result (client/list-orders
                              :page (or page 0)
                              :limit (or limit 10))]
                  (log/info "ORDERS-LIST: Got result: %s" (select-keys result [:success :error :message]))
                  (if (:success result)
                    (do
                      (log/info "ORDERS-LIST: Returning success result")
                      {:result {:content [{:type "text" 
                                          :text (str "Retrieved " (count (:items (:data result))) " orders")}]
                               :isError false
                               :structuredContent (:data result)}})
                    (do
                      (log/info "ORDERS-LIST: Returning error result")
                      {:result {:content [{:type "text" 
                                          :text (str "Error: " (:message result))}]
                               :isError true
                               :structuredContent {:error (:error result)
                                                  :message (:message result)
                                                  :status (:status result)}}})))))})

(defn orders-get-tool []
  {:name "orders_get"
   :description "Get an order by ID"
   :parameters [{:name "order_id"
                 :type "string"
                 :description "Order ID (must be valid 24-character MongoDB ObjectId)"
                 :required true}]
   :handler (fn [params]
              (let [{:keys [order_id]} params
                    result (client/get-order order_id)]
                (if (:success result)
                  {:result {:content [{:type "text" 
                                      :text "Operation completed successfully"}]
                           :isError false
                           :structuredContent (:data result)}}
                  {:result {:content [{:type "text" 
                                      :text (str "Error: " (:message result))}]
                           :isError true
                           :structuredContent {:error (:error result)
                                              :message (:message result)
                                              :status (:status result)}}})))})

(defn orders-create-tool []
  {:name "orders_create"
   :description "Create a new order"
   :parameters [{:name "collection_id"
                 :type "string"
                 :description "Collection ID"
                 :required true}
                {:name "products"
                 :type "array"
                 :description "Array of products to order"
                 :required true}
                {:name "currency"
                 :type "string"
                 :description "Currency code (e.g., USD, EUR)"
                 :required true}
                {:name "requested_delivery_date"
                 :type "string"
                 :description "Requested delivery date in ISO format"
                 :required false}]
   :handler (fn [params]
              (let [order-data (select-keys params [:collection_id :products :currency :requested_delivery_date])
                    result (client/create-order order-data)]
                (if (:success result)
                  {:result {:content [{:type "text" 
                                      :text "Operation completed successfully"}]
                           :isError false
                           :structuredContent (:data result)}}
                  {:result {:content [{:type "text" 
                                      :text (str "Error: " (:message result))}]
                           :isError true
                           :structuredContent {:error (:error result)
                                              :message (:message result)
                                              :status (:status result)}}})))})

;; Inventory Tools
(defn inventory-update-tool []
  {:name "inventory_update"
   :description "Update product inventory quantities"
   :parameters [{:name "products"
                 :type "array"
                 :description "Array of products with inventory updates"
                 :required true}]
   :handler (fn [params]
              (log/debug "INVENTORY-UPDATE: Starting with %d products" (count (:products params)))
              (log/debug "INVENTORY-UPDATE: Products data: %s" (:products params))
              (let [inventory-data {:products (:products params)}]
                (log/debug "INVENTORY-UPDATE: Calling client/update-inventory")
                (let [result (client/update-inventory inventory-data)]
                  (log/debug "INVENTORY-UPDATE: API result: success=%s error=%s status=%s"
                             (:success result) (:error result) (:status result))
                  (if (:success result)
                    (do
                      (log/info "INVENTORY-UPDATE: Successfully updated inventory")
                      {:result {:content [{:type "text" 
                                          :text "Inventory updated successfully"}]
                               :isError false
                               :structuredContent {:updatedProducts (:data result)
                                                  :status "success"
                                                  :count (count (:data result))}}})
                    (do
                      (log/error "INVENTORY-UPDATE: Failed with error: %s (status: %s)"
                                 (:message result) (:status result))
                      {:result {:content [{:type "text" 
                                          :text (str "Error: " (:message result))}]
                               :isError true
                               :structuredContent {:error (:error result)
                                                  :message (:message result)
                                                  :status (:status result)
                                                  :data (:data result)}}})))))})

;; Admin Tools
(defn admin-generate-api-key-tool []
  {:name "admin_generate_api_key"
   :description "Generate an API key for an entity (Admin only)"
   :parameters [{:name "entity_id"
                 :type "string"
                 :description "Entity ID for which to generate API key"
                 :required true}]
   :handler (fn [params]
              (let [entity-data {:entity_id (:entity_id params)}
                    result (client/generate-api-key entity-data)]
                (if (:success result)
                  {:result {:content [{:type "text" 
                                      :text "Operation completed successfully"}]
                           :isError false
                           :structuredContent (:data result)}}
                  {:result {:content [{:type "text" 
                                      :text (str "Error: " (:message result))}]
                           :isError true
                           :structuredContent {:error (:error result)
                                              :message (:message result)
                                              :status (:status result)}}})))})

;; Tool registry
(defn all-tools
  "Return all available MCP tools for Retail API"
  []
  [(collections-get-tool)
   (collections-get-by-id-tool)
   (collections-create-tool)
   (collections-update-tool)
   (collections-products-tool)
   (collections-add-products-tool)
   (collections-remove-products-tool)
   (collections-modify-product-tool)
   (collections-remove-all-products-tool)
   (orders-list-tool)
   (orders-get-tool)
   (orders-create-tool)
   (inventory-update-tool)
   (admin-generate-api-key-tool)])

(defn tool-by-name
  "Get a tool by its name"
  [tool-name]
  (first (filter #(= (:name %) tool-name) (all-tools))))
