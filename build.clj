(ns build
  (:require [clojure.tools.build.api :as b]))

(def lib 'retail/mcp-server)
(def version "0.1.0")
(def class-dir "target/classes")
(def uber-file (format "target/%s-%s.jar" (name lib) version))
(def native-binary "target/retail-mcp-server")

;; Clean build artifacts
(defn clean [_]
  (b/delete {:path "target"}))

;; Compile Clojure source
(defn compile-clj [_]
  (b/compile-clj {:basis (b/create-basis {:aliases [:native]})
                  :src-dirs ["src"]
                  :class-dir class-dir
                  :compile-opts {:direct-linking true
                                 :elide-meta [:doc :file :line :added]}}))

;; Copy resources
(defn copy-resources [_]
  (b/copy-dir {:src-dirs ["resources"]
               :target-dir class-dir}))

;; Create uberjar
(defn uberjar [_]
  (clean nil)
  (compile-clj nil)
  (copy-resources nil)
  (b/uber {:class-dir class-dir
           :uber-file uber-file
           :basis (b/create-basis {:aliases [:native]})
           :main 'retail.mcp-server.core}))

;; Build native image with GraalVM
(defn native-image [_]
  (uberjar nil)
  (let [graal-home (or (System/getenv "GRAALVM_HOME") 
                       (System/getenv "JAVA_HOME"))]
    (when-not graal-home
      (throw (Exception. "GRAALVM_HOME or JAVA_HOME must be set")))
    
    (println "Building native image with GraalVM...")
    (println "GraalVM Home:" graal-home)
    (println "Recommended: Use latest GraalVM 24+ for JDK 21+ or GraalVM 23.1+ for best performance")
    
    (b/process {:command-args [(str graal-home "/bin/native-image")
                               "--no-fallback"
                               "--initialize-at-build-time"
                               "--enable-http"
                               "--enable-https" 
                               "--enable-url-protocols=http,https"
                               "-H:+ReportExceptionStackTraces"
                               "-H:IncludeResources=.*\\.properties$"
                               "-H:IncludeResources=.*\\.json$"
                               "-H:IncludeResources=.*\\.edn$"
                               "-H:IncludeResources=logback.*\\.xml$"
                               "-H:ReflectionConfigurationFiles=resources/META-INF/native-image/reflect-config.json"
                               "--initialize-at-build-time=clojure"
                               "--gc=serial"   ; Serial GC works on all platforms (G1 only on Linux)
                               "-O3"           ; Maximum optimization for production
                               "-march=native" ; Use native CPU features
                               "-jar" uber-file
                               native-binary]})
    (println "Native binary created at:" native-binary)))

;; Quick build for development (faster compilation)
(defn quick-native [_]
  (uberjar nil)
  (let [graal-home (or (System/getenv "GRAALVM_HOME") 
                       (System/getenv "JAVA_HOME"))]
    (when-not graal-home
      (throw (Exception. "GRAALVM_HOME or JAVA_HOME must be set")))
    
    (println "Building QUICK native image for development...")
    (println "GraalVM Home:" graal-home)
    
    (b/process {:command-args [(str graal-home "/bin/native-image")
                               "--no-fallback"
                               "-Ob"  ; Quick build mode (much faster)
                               "--initialize-at-build-time"
                               "--enable-http"
                               "--enable-https"
                               "-H:IncludeResources=.*\\.properties$"
                               "-H:IncludeResources=.*\\.json$"
                               "-H:IncludeResources=.*\\.edn$"
                               "-H:IncludeResources=logback.*\\.xml$"
                               "-H:ReflectionConfigurationFiles=resources/META-INF/native-image/reflect-config.json"
                               "--initialize-at-build-time=clojure"
                               "--gc=serial"  ; Faster builds with serial GC
                               "-O1"  ; Basic optimization for dev builds
                               "-jar" uber-file
                               native-binary]})
    (println "Quick native binary created at:" native-binary)))

;; Default task
(defn ci [_]
  (clean nil)
  (uberjar nil))
