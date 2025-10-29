(ns retail.mcp-server.retail-client-test
  "Comprehensive tests for retail-client to achieve high coverage"
  (:require [clojure.test :refer [deftest testing is]]
            [retail.mcp-server.retail-client :as client]
            [org.httpkit.client :as http]
            [jsonista.core :as json]
            [clojure.spec.alpha :as s]))

;; Test fixtures and mocks
(def test-config
  {:retail-api {:base-url "https://test-api.kingpin.global/entity-service/"
                 :api-key "test-api-key"}})

(defn mock-successful-response [body]
  {:status 200
   :body (json/write-value-as-string body)
   :headers {"content-type" "application/json"}})

(defn mock-error-response [status body]
  {:status status
   :body (json/write-value-as-string body)
   :headers {"content-type" "application/json"}})

(defn mock-timeout-response []
  {:timeout true})

;; Response handling tests
(deftest test-handle-response-success
  (testing "handles successful 200 responses"
    (let [response {:status 200
                    :body (json/write-value-as-string {:data "test"})}
          result (client/handle-response response)]
      (is (:success result))
      (is (= {:data "test"} (:data result)))
      (is (= 200 (:status result)))))

  (testing "handles successful 201 responses"
    (let [response {:status 201
                    :body (json/write-value-as-string {:id "created"})}
          result (client/handle-response response)]
      (is (:success result))
      (is (= {:id "created"} (:data result)))
      (is (= 201 (:status result))))))

(deftest test-handle-response-errors
  (testing "handles 401 unauthorized"
    (let [response {:status 401 :body "Unauthorized"}
          result (client/handle-response response)]
      (is (not (:success result)))
      (is (= "unauthorized" (:error result)))
      (is (= "Invalid API key" (:message result)))
      (is (= 401 (:status result)))))

  (testing "handles 404 not found"
    (let [response {:status 404 :body "Not Found"}
          result (client/handle-response response)]
      (is (not (:success result)))
      (is (= "not-found" (:error result)))
      (is (= "Resource not found" (:message result)))
      (is (= 404 (:status result)))))

  (testing "handles 429 rate limit with headers"
    (let [response {:status 429
                    :body "Rate Limited"
                    :headers {"x-ratelimit-limit" "100"
                              "x-ratelimit-remaining" "0"
                              "x-ratelimit-reset" "60"}}
          result (client/handle-response response)]
      (is (not (:success result)))
      (is (= "rate-limit-exceeded" (:error result)))
      (is (= "Rate limit exceeded" (:message result)))
      (is (= 429 (:status result)))
      (is (contains? (:headers result) "x-ratelimit-limit"))))

  (testing "handles generic error responses"
    (let [response {:status 500 :body "Internal Error"}
          result (client/handle-response response)]
      (is (not (:success result)))
      (is (= "api-error" (:error result)))
      (is (string? (:message result)))
      (is (= 500 (:status result))))))

;; Configuration and validation tests
(deftest test-make-request-headers
  (testing "creates proper request headers"
    (let [headers (client/make-request-headers "test-key")]
      (is (= "test-key" (get headers "x-api-key")))
      (is (= "application/json" (get headers "Content-Type")))
      (is (= "application/json" (get headers "Accept")))
      (is (.contains (get headers "User-Agent") "Retail MCP Server")))))

;; API request tests with mocking
(deftest test-make-api-request-validation
  (testing "returns error for missing API key"
    (with-redefs [client/load-config (fn [] {:retail-api {:base-url "test"}})]
      (let [result (client/make-api-request :get "/test" {})]
        (is (not (:success result)))
        (is (= "missing-api-key" (:error result))))))

  (testing "returns error for empty API key"
    (with-redefs [client/load-config (fn [] {:retail-api {:base-url "test" :api-key ""}})]
      (let [result (client/make-api-request :get "/test" {})]
        (is (not (:success result)))
        (is (= "missing-api-key" (:error result))))))

  (testing "returns error for NOT_SET API key"
    (with-redefs [client/load-config (fn [] {:retail-api {:base-url "test" :api-key "NOT_SET"}})]
      (let [result (client/make-api-request :get "/test" {})]
        (is (not (:success result)))
        (is (= "missing-api-key" (:error result))))))

  (testing "returns error for missing base URL"
    (with-redefs [client/load-config (fn [] {:retail-api {:api-key "test"}})]
      (let [result (client/make-api-request :get "/test" {})]
        (is (not (:success result)))
        (is (= "missing-base-url" (:error result)))))))

(deftest test-make-api-request-http-errors
  (testing "handles connection failures"
    (with-redefs [client/load-config (fn [] test-config)
                  http/get (fn [_ _] (throw (java.net.ConnectException. "Connection refused")))]
      (let [result (client/make-api-request :get "/test" {})]
        (is (not (:success result)))
        (is (= "connection-failed" (:error result))))))

  (testing "handles socket timeouts"
    (with-redefs [client/load-config (fn [] test-config)
                  http/get (fn [_ _] (throw (java.net.SocketTimeoutException. "Read timed out")))]
      (let [result (client/make-api-request :get "/test" {})]
        (is (not (:success result)))
        (is (= "timeout" (:error result))))))

  (testing "handles generic exceptions"
    (with-redefs [client/load-config (fn [] test-config)
                  http/get (fn [_ _] (throw (Exception. "Generic error")))]
      (let [result (client/make-api-request :get "/test" {})]
        (is (not (:success result)))
        (is (= "network-error" (:error result))))))

  (testing "handles timeout response"
    (with-redefs [client/load-config (fn [] test-config)
                  http/get (fn [_ _] (promise))] ; This will timeout
      (let [result (client/make-api-request :get "/test" {})]
        (is (not (:success result)))
        (is (= "timeout" (:error result)))))))

(deftest test-make-api-request-methods
  (testing "supports all HTTP methods"
    (let [methods-called (atom [])]
      (with-redefs [client/load-config (fn [] test-config)
                    http/get (fn [_ _] (swap! methods-called conj :get) (promise))
                    http/post (fn [_ _] (swap! methods-called conj :post) (promise))
                    http/put (fn [_ _] (swap! methods-called conj :put) (promise))
                    http/delete (fn [_ _] (swap! methods-called conj :delete) (promise))]
        (client/make-api-request :get "/test" {})
        (client/make-api-request :post "/test" {})
        (client/make-api-request :put "/test" {})
        (client/make-api-request :delete "/test" {})
        (is (= [:get :post :put :delete] @methods-called))))))

;; Collections API tests
(deftest test-collections-api
  (testing "list-collections with parameters"
    (with-redefs [client/make-api-request
                  (fn [method endpoint opts]
                    (is (= :get method))
                    (is (= "/v1/integrations/collections" endpoint))
                    (is (= {"page" 2 "limit" 5} (:query-params opts)))
                    {:success true :data {:collections []}})]
      (let [result (client/list-collections :page 2 :limit 5)]
        (is (:success result)))))

  (testing "get-collection"
    (with-redefs [client/make-api-request
                  (fn [method endpoint _opts]
                    (is (= :get method))
                    (is (= "/v1/integrations/collections/test-id" endpoint))
                    {:success true :data {:id "test-id"}})]
      (let [result (client/get-collection "test-id")]
        (is (:success result)))))

  (testing "create-collection"
    (with-redefs [client/make-api-request
                  (fn [method endpoint opts]
                    (is (= :post method))
                    (is (= "/v1/integrations/collections" endpoint))
                    (is (contains? opts :body))
                    {:success true :data {:id "new-id"}})]
      (let [result (client/create-collection {:name "Test Collection"})]
        (is (:success result)))))

  (testing "update-collection"
    (with-redefs [client/make-api-request
                  (fn [method endpoint _opts]
                    (is (= :put method))
                    (is (= "/v1/integrations/collections/test-id" endpoint))
                    {:success true :data {:id "test-id"}})]
      (let [result (client/update-collection "test-id" {:status "live"})]
        (is (:success result)))))

  (testing "delete-collection"
    (with-redefs [client/make-api-request
                  (fn [method endpoint _opts]
                    (is (= :delete method))
                    (is (= "/v1/integrations/collections/test-id" endpoint))
                    {:success true :data {:deleted true}})]
      (let [result (client/delete-collection "test-id")]
        (is (:success result))))))

(deftest test-collections-products-api
  (testing "add-products-to-collection"
    (with-redefs [client/make-api-request
                  (fn [method endpoint opts]
                    (is (= :post method))
                    (is (= "/v1/integrations/collections/test-id/products" endpoint))
                    (is (contains? opts :body))
                    {:success true :data []})]
      (let [result (client/add-products-to-collection "test-id" {:products []})]
        (is (:success result)))))

  (testing "remove-products-from-collection"
    (with-redefs [client/make-api-request
                  (fn [method endpoint opts]
                    (is (= :delete method))
                    (is (= "/v1/integrations/collections/test-id/products" endpoint))
                    (is (= {:productIds ["prod-1"]} (:body opts)))
                    {:success true :data {:removed 1}})]
      (let [result (client/remove-products-from-collection "test-id" ["prod-1"])]
        (is (:success result)))))

  (testing "list-collection-products with defaults"
    (with-redefs [client/make-api-request
                  (fn [method endpoint opts]
                    (is (= :get method))
                    (is (= "/v1/integrations/collections/test-id/products" endpoint))
                    (is (= {"page" 0 "limit" 10} (:query-params opts)))
                    {:success true :data {:products []}})]
      (let [result (client/list-collection-products "test-id")]
        (is (:success result)))))

  (testing "modify-product-in-collection"
    (with-redefs [client/make-api-request
                  (fn [method endpoint _opts]
                    (is (= :put method))
                    (is (= "/v1/integrations/collections/product/prod-id" endpoint))
                    {:success true :data {:modified true}})]
      (let [result (client/modify-product-in-collection "prod-id" {:price 100})]
        (is (:success result)))))

  (testing "remove-all-products-from-collection"
    (with-redefs [client/make-api-request
                  (fn [method endpoint _opts]
                    (is (= :delete method))
                    (is (= "/v1/integrations/collections/test-id/products/all" endpoint))
                    {:success true :data {:success true}})]
      (let [result (client/remove-all-products-from-collection "test-id")]
        (is (:success result))))))

;; Orders API tests
(deftest test-orders-api
  (testing "list-orders with defaults"
    (with-redefs [client/make-api-request
                  (fn [method endpoint opts]
                    (is (= :get method))
                    (is (= "/v1/integrations/orders" endpoint))
                    (is (= {"page" 0 "limit" 10} (:query-params opts)))
                    {:success true :data {:orders []}})]
      (let [result (client/list-orders)]
        (is (:success result)))))

  (testing "get-order"
    (with-redefs [client/make-api-request
                  (fn [method endpoint _opts]
                    (is (= :get method))
                    (is (= "/v1/integrations/orders/order-id" endpoint))
                    {:success true :data {:id "order-id"}})]
      (let [result (client/get-order "order-id")]
        (is (:success result)))))

  (testing "create-order"
    (with-redefs [client/make-api-request
                  (fn [method endpoint opts]
                    (is (= :post method))
                    (is (= "/v1/integrations/orders" endpoint))
                    (is (contains? opts :body))
                    {:success true :data {:id "new-order"}})]
      (let [result (client/create-order {:collection_id "test" :products [] :currency "USD"})]
        (is (:success result))))))

;; Inventory and Admin API tests  
(deftest test-inventory-api
  (testing "update-inventory"
    (with-redefs [client/make-api-request
                  (fn [method endpoint _opts]
                    (is (= :put method))
                    (is (= "/v1/integrations/inventory" endpoint))
                    {:success true :data {:updated true}})]
      (let [result (client/update-inventory {:products []})]
        (is (:success result))))))

(deftest test-admin-api
  (testing "generate-api-key"
    (with-redefs [client/make-api-request
                  (fn [method endpoint _opts]
                    (is (= :post method))
                    (is (= "/admin/integrations/api-key" endpoint))
                    {:success true :data {:apiKey "new-key"}})]
      (let [result (client/generate-api-key {:entity_id "test"})]
        (is (:success result))))))

;; API health check tests
(deftest test-check-api-connectivity
  (testing "successful connectivity check"
    (with-redefs [client/make-api-request
                  (fn [_ _ _] {:success true})]
      (let [result (client/check-api-connectivity)]
        (is (:success result))
        (is (= :healthy (:status result))))))

  (testing "failed connectivity check"
    (with-redefs [client/make-api-request
                  (fn [_ _ _] {:success false :error "timeout" :message "Timeout"})]
      (let [result (client/check-api-connectivity)]
        (is (not (:success result)))
        (is (= :unhealthy (:status result))))))

  (testing "connectivity check exception handling"
    (with-redefs [client/make-api-request
                  (fn [_ _ _] (throw (Exception. "Connection error")))]
      (let [result (client/check-api-connectivity)]
        (is (not (:success result)))
        (is (= :unhealthy (:status result)))
        (is (= :connectivity-check-failed (:error result)))))))

;; Parameter validation tests
(deftest test-parameter-validation
  (testing "validates page parameter spec"
    (is (s/valid? :retail.mcp-server.retail-client/page 0))
    (is (s/valid? :retail.mcp-server.retail-client/page 5))
    (is (not (s/valid? :retail.mcp-server.retail-client/page -1))))

  (testing "validates limit parameter spec"
    (is (s/valid? :retail.mcp-server.retail-client/limit 10))
    (is (s/valid? :retail.mcp-server.retail-client/limit 100))
    (is (not (s/valid? :retail.mcp-server.retail-client/limit 0)))
    (is (not (s/valid? :retail.mcp-server.retail-client/limit 101))))

  (testing "validates string parameters"
    (is (s/valid? :retail.mcp-server.retail-client/collection-id "68d916736c89c253fa6b127b"))
    (is (s/valid? :retail.mcp-server.retail-client/order-id "68d916736c89c253fa6b127c"))
    (is (s/valid? :retail.mcp-server.retail-client/api-key "kp_test_key"))
    (is (not (s/valid? :retail.mcp-server.retail-client/collection-id "")))
    (is (not (s/valid? :retail.mcp-server.retail-client/collection-id nil))))

  (testing "validates currency parameter"
    (is (s/valid? :retail.mcp-server.retail-client/currency "USD"))
    (is (s/valid? :retail.mcp-server.retail-client/currency "EUR"))
    (is (not (s/valid? :retail.mcp-server.retail-client/currency "INVALID")))))

(deftest test-validate-params-function
  (testing "validate-params throws on invalid params"
    (is (thrown? Exception
                 (client/validate-params :retail.mcp-server.retail-client/page "invalid"))))

  (testing "validate-params passes on valid params"
    (is (nil? (client/validate-params :retail.mcp-server.retail-client/page 5)))))

;; Request option tests
(deftest test-api-request-options
  (testing "handles custom API key and base URL"
    (with-redefs [http/get (fn [url opts]
                             (is (.contains url "custom-base"))
                             (is (= "custom-key" (get-in opts [:headers "x-api-key"])))
                             (promise))]
      (client/make-api-request :get "/test"
                               {:api-key "custom-key"
                                :base-url "https://custom-base.com/"}))))

;; Configuration loading test
(deftest test-load-config
  (testing "load-config function exists and returns map"
    (let [config (client/load-config)]
      (is (map? config)))))