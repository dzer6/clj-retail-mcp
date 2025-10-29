(ns retail.mcp-server.retail-client
  "HTTP client for Retail API integration - Uses native HTTP client instead of 
   generated code due to incomplete OpenAPI specification"
  (:require [org.httpkit.client :as http]
            [jsonista.core :as json]
            [clojure.tools.logging :as log]
            [aero.core :as aero]
            [clojure.java.io :as io]
            [clojure.spec.alpha :as s]))

;; JSON mapper with kebab-case key transformation
(def mapper
  (json/object-mapper
   {:decode-key-fn true
    :encode-key-fn name}))

;; Data validation specs
(s/def ::page (s/and int? (s/or :zero zero? :pos pos?)))
(s/def ::limit (s/and int? pos? #(<= % 100)))
(s/def ::collection-id (s/and string? seq #(re-matches #"^[0-9a-fA-F]{24}$" %)))
(s/def ::order-id (s/and string? seq #(re-matches #"^[0-9a-fA-F]{24}$" %)))
(s/def ::product-id (s/and string? seq #(re-matches #"^[0-9a-fA-F]{24}$" %)))
(s/def ::api-key (s/and string? seq))
(s/def ::currency #{"USD" "EUR" "GBP" "CAD" "AUD"})
(s/def ::collection-type #{"inStock" "preOrder" "custom"})

;; Validation helpers
(defn validate-params [spec params]
  (when-not (s/valid? spec params)
    (throw (ex-info "Invalid parameters"
                    {:errors (s/explain-data spec params)
                     :params params}))))

(defn load-config []
  (aero/read-config (io/resource "config.edn")))

(defn make-request-headers [api-key]
  {"x-api-key" api-key
   "Content-Type" "application/json"
   "Accept" "application/json"
   "User-Agent" "Retail MCP Server/1.0.0"})

(defn handle-response [response]
  (let [status (:status response)
        body (:body response)]
    (cond
      (<= 200 status 299)
      {:success true
       :data (when body (json/read-value body mapper))
       :status status}

      (= 401 status)
      {:success false
       :error "unauthorized"
       :message "Invalid API key"
       :status status}

      (= 429 status)
      {:success false
       :error "rate-limit-exceeded"
       :message "Rate limit exceeded"
       :status status
       :headers (select-keys (:headers response)
                             ["x-ratelimit-limit" "x-ratelimit-remaining" "x-ratelimit-reset"])}

      (= 404 status)
      {:success false
       :error "not-found"
       :message "Resource not found"
       :status status}

      :else
      {:success false
       :error "api-error"
       :message (str "API request failed with status " status)
       :status status
       :body body})))

(defn make-api-request
  "Make a request to the Retail API"
  [method endpoint {:keys [query-params body api-key base-url]}]
  (let [config (load-config)
        api-key (or api-key (get-in config [:retail-api :api-key]))
        base-url (or base-url (get-in config [:retail-api :base-url]))]

    ;; Validate API key before making request
    (log/debug "ENV-VALIDATION: API key configured: %s, Base URL: %s"
               (if api-key "YES" "NO") base-url)
    (log/info "MAKE-API-REQUEST: Validating API configuration for %s %s" (name method) endpoint)
    (cond
      (or (nil? api-key) (= api-key "NOT_SET") (empty? (str api-key)))
      (do
        (log/warn "RETAIL_API_KEY is not configured - API requests will fail")
        (log/info "MAKE-API-REQUEST: Returning missing-api-key error immediately")
        {:success false
         :error "missing-api-key"
         :message "RETAIL_API_KEY environment variable is not set"})

      (or (nil? base-url) (empty? base-url))
      (do
        (log/error "Base URL is not configured")
        {:success false
         :error "missing-base-url"
         :message "Base URL is not configured"})

      :else
      (let [url (str base-url endpoint)
            request-opts (cond-> {:headers (make-request-headers api-key)
                                  :timeout 5000  ; 5 second total timeout for http-kit (reasonable for API calls)
                                  :keepalive 30000} ; 30s keep-alive for connection reuse
                           query-params (assoc :query-params query-params)
                           body (assoc :body (json/write-value-as-string body mapper)))]

        (log/info "MAKE-API-REQUEST: Starting %s %s" (name method) endpoint)

        (try
          (let [start-time (System/currentTimeMillis)]
            (log/info "MAKE-API-REQUEST: Creating %s request promise to %s" (name method) url)
            (let [response-promise (case method
                                     :get (http/get url request-opts)
                                     :post (http/post url request-opts)
                                     :put (http/put url request-opts)
                                     :delete (http/delete url request-opts))]
              (log/info "MAKE-API-REQUEST: Promise created, waiting for response with 5s timeout")
            ;; Deref with timeout to prevent hangs - match http-kit timeout to avoid race condition
              (let [response (deref response-promise 5000 {:timeout true})
                    duration (- (System/currentTimeMillis) start-time)]
                (log/info "MAKE-API-REQUEST: Deref completed in %d ms, timeout=%s" duration (:timeout response))

              ;; Check if we got a timeout
                (if (:timeout response)
                  (do
                    (log/error "HTTP-CLIENT: API request timed out after 5s: %s %s (duration: %dms)"
                               (name method) endpoint duration)
                    {:success false
                     :error "timeout"
                     :message "API request timed out - check network connectivity and API availability"})
                  (do
                    (log/debug "HTTP-CLIENT: API request completed in %d ms with status %d for %s %s"
                               duration (:status response) (name method) endpoint)
                    (let [handled-response (handle-response response)]
                      (log/debug "HTTP-CLIENT: Response handled: success=%s error=%s"
                                 (:success handled-response) (:error handled-response))
                      handled-response))))))

          (catch java.net.SocketTimeoutException _e
            (log/warn "API request timed out: %s %s" (name method) endpoint)
            {:success false
             :error "timeout"
             :message "API request timed out - check network connectivity and API availability"})

          (catch java.net.ConnectException e
            (log/warn "Connection failed: %s" (.getMessage e))
            {:success false
             :error "connection-failed"
             :message "Could not connect to Retail API - check network connectivity and base URL"})

          (catch Exception e
            (log/error e "Failed to make API request: %s %s" (name method) endpoint)
            {:success false
             :error "network-error"
             :message (.getMessage e)}))))))

;; API Health Check
(defn check-api-connectivity
  "Check if the Retail API is accessible with current configuration"
  [& {:keys [api-key base-url]}]
  (try
    (let [result (make-api-request :get "/v1/integrations/collections"
                                   {:query-params {"page" 0 "limit" 1}
                                    :api-key api-key
                                    :base-url base-url})]
      (if (:success result)
        {:success true
         :message "Retail API is accessible and authentication is working"
         :status :healthy}
        {:success false
         :error (:error result)
         :message (str "API connectivity check failed: " (:message result))
         :status :unhealthy}))
    (catch Exception e
      {:success false
       :error :connectivity-check-failed
       :message (str "Failed to check API connectivity: " (.getMessage e))
       :status :unhealthy})))

;; Collections API
(defn list-collections
  "Get all collections for the authenticated entity"
  [& {:keys [page limit api-key base-url] :or {page 0 limit 10}}]
  (make-api-request :get "/v1/integrations/collections"
                    {:query-params {"page" page "limit" limit}
                     :api-key api-key
                     :base-url base-url}))

(defn get-collection
  "Get a collection by ID"
  [collection-id & {:keys [api-key base-url]}]
  (make-api-request :get (str "/v1/integrations/collections/" collection-id)
                    {:api-key api-key
                     :base-url base-url}))

(defn create-collection
  "Create a new collection"
  [collection-data & {:keys [api-key base-url]}]
  (make-api-request :post "/v1/integrations/collections"
                    {:body collection-data
                     :api-key api-key
                     :base-url base-url}))

(defn update-collection
  "Update a collection"
  [collection-id collection-data & {:keys [api-key base-url]}]
  (make-api-request :put (str "/v1/integrations/collections/" collection-id)
                    {:body collection-data
                     :api-key api-key
                     :base-url base-url}))

(defn delete-collection
  "Delete a collection"
  [collection-id & {:keys [api-key base-url]}]
  (make-api-request :delete (str "/v1/integrations/collections/" collection-id)
                    {:api-key api-key
                     :base-url base-url}))

(defn add-products-to-collection
  "Add products to a collection"
  [collection-id products-data & {:keys [api-key base-url]}]
  (make-api-request :post (str "/v1/integrations/collections/" collection-id "/products")
                    {:body products-data
                     :api-key api-key
                     :base-url base-url}))

(defn remove-products-from-collection
  "Remove products from a collection"
  [collection-id product-ids & {:keys [api-key base-url]}]
  (make-api-request :delete (str "/v1/integrations/collections/" collection-id "/products")
                    {:body {:productIds product-ids}
                     :api-key api-key
                     :base-url base-url}))

(defn list-collection-products
  "Get products in a collection"
  [collection-id & {:keys [page limit api-key base-url] :or {page 0 limit 10}}]
  (make-api-request :get (str "/v1/integrations/collections/" collection-id "/products")
                    {:query-params {"page" page "limit" limit}
                     :api-key api-key
                     :base-url base-url}))

(defn modify-product-in-collection
  "Modify a product within a collection"
  [product-id product-data & {:keys [api-key base-url]}]
  (make-api-request :put (str "/v1/integrations/collections/product/" product-id)
                    {:body product-data
                     :api-key api-key
                     :base-url base-url}))

(defn remove-all-products-from-collection
  "Remove all products from a collection"
  [collection-id & {:keys [api-key base-url]}]
  (make-api-request :delete (str "/v1/integrations/collections/" collection-id "/products/all")
                    {:api-key api-key
                     :base-url base-url}))

;; Orders API
(defn list-orders
  "Get all orders"
  [& {:keys [page limit api-key base-url] :or {page 0 limit 10}}]
  (log/info "LIST-ORDERS: Starting with page=%s limit=%s" page limit)
  (let [result (make-api-request :get "/v1/integrations/orders"
                                 {:query-params {"page" page "limit" limit}
                                  :api-key api-key
                                  :base-url base-url})]
    (log/info "LIST-ORDERS: Completed with result: %s" (select-keys result [:success :error :message]))
    result))

(defn get-order
  "Get an order by ID"
  [order-id & {:keys [api-key base-url]}]
  (make-api-request :get (str "/v1/integrations/orders/" order-id)
                    {:api-key api-key
                     :base-url base-url}))

(defn create-order
  "Create a new order"
  [order-data & {:keys [api-key base-url]}]
  (make-api-request :post "/v1/integrations/orders"
                    {:body order-data
                     :api-key api-key
                     :base-url base-url}))

;; Inventory API
(defn update-inventory
  "Update product inventory quantities"
  [inventory-data & {:keys [api-key base-url]}]
  (make-api-request :put "/v1/integrations/inventory"
                    {:body inventory-data
                     :api-key api-key
                     :base-url base-url}))

;; Admin API
(defn generate-api-key
  "Generate an API key for an entity"
  [entity-data & {:keys [api-key base-url]}]
  (make-api-request :post "/admin/integrations/api-key"
                    {:body entity-data
                     :api-key api-key
                     :base-url base-url}))
