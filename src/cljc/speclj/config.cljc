(ns speclj.config
  (:require [clojure.string :as str]
            [speclj.platform :as platform]))

;; These are declared but left unbound; code checks whether they are bound.
;; In Scittle an unbound var is truthy, so there they get an explicit nil.
#?(:scittle
   (do (def ^:dynamic *parent-description* nil)
       (def ^:dynamic *profile?* nil)
       (def ^:dynamic *reporter-names* nil)
       (def ^:dynamic *reporters* nil)
       (def ^:dynamic *runner* nil)
       (def ^:dynamic *runner-name* nil)
       (def ^:dynamic *specs* nil)
       (def ^:dynamic *sources* nil))
   :default
   (do (declare ^:dynamic *parent-description*)
       (declare ^:dynamic *profile?*)
       (declare ^:dynamic *reporter-names*)
       (declare ^:dynamic *reporters*)
       (declare ^:dynamic *runner*)
       (declare ^:dynamic *runner-name*)
       (declare ^:dynamic *specs*)
       (declare ^:dynamic *sources*)))

(def default-reporters (atom nil))

(defn active-reporters []
  (if #?(:cljs *reporters* :default (bound? #'*reporters*))
    *reporters*
    (if-let [reporters @default-reporters]
      reporters
      (throw (new #?(:cljs js/Error :default Exception) "*reporters* is unbound and no default value has been provided")))))

(def default-runner (atom nil))
(def default-runner-fn (atom nil))

(defn ^:export active-runner []
  (if #?(:cljs *runner* :default (bound? #'*runner*))
    *runner*
    (if-let [runner @default-runner]
      runner
      (throw (new #?(:cljs js/Error :default Exception)
                  "*runner* is unbound and no default value has been provided")))))

(def ^:dynamic *omit-pending?* false)
(def ^:dynamic *color?* false)
(def ^:dynamic *full-stack-trace?* false)
(def ^:dynamic *tag-filter* {:include #{} :exclude #{}})
(def ^:dynamic *line-targets* {})

(def default-config
  {:specs        ["spec"]
   :sources      ["src"]
   :runner       "standard"
   :reporters    ["progress"]
   :tags         []
   :omit-pending false})

#?(:cljs
   (defn config-bindings [] (throw "Not Supported in ClojureScript"))

   :default
   (defn config-bindings
     "Returns a map of vars to values for all the ear-muffed vars in the speclj.config namespace.
     Can be used in (with-bindings ...) call to load a configuration state"
     []
     (let [ns              (the-ns 'speclj.config)
           all-vars        (dissoc (ns-interns ns) '*parent-description*)
           non-config-keys (remove #(str/starts-with? (name %) "*") (keys all-vars))
           config-vars     (apply dissoc all-vars non-config-keys)]
       (reduce #(assoc %1 %2 (deref %2)) {} (vals config-vars)))))

(defn- invoke-by-name [ns-name fn-name]
  ;; Scittle's namespaces are not JavaScript globals, so resolve the var.
  ;; Compiled ClojureScript can't resolve a symbol built at runtime.
  #?(:scittle ((resolve (symbol ns-name fn-name)))
     :default (platform/dynamically-invoke ns-name fn-name)))

(defn load-runner [name]
  (try
    (invoke-by-name (str "speclj.run." name) (str "new-" name "-runner"))
    (catch #?(:cljs :default :default Exception) e
      (throw (new #?(:cljs js/Error :default Exception) (str "Failed to load runner: " name) e)))))

(defn- load-reporter-by-name [name]
  (try
    (invoke-by-name (str "speclj.report." name) (str "new-" name "-reporter"))
    (catch #?(:cljs :default :default Exception) e
      (throw (new #?(:cljs js/Error :default Exception) (str "Failed to load reporter: " name) e)))))

(defn- load-reporter-by-name? [name-or-object]
  #?(:default (string? name-or-object)
     :clj     (->> name-or-object
                   (instance? (Class/forName "speclj.reporting.Reporter"))
                   not)))

(defn load-reporter [name-or-object]
  (cond-> name-or-object
          (load-reporter-by-name? name-or-object)
          load-reporter-by-name))

(defn- parse-tag [tag]
  (let [tag (name tag)]
    (if (str/starts-with? tag "~")
      [:excludes (str/replace tag #"^~" "")]
      [:includes tag])))

(defn- with-tag [tag-filter tag]
  (let [[flag value] (parse-tag tag)]
    (update tag-filter flag conj (keyword value))))

(defn parse-tags [tags]
  (reduce with-tag {:includes #{} :excludes #{}} tags))

#?(:cljs
   (defn config-mappings [_] (throw "Not Supported in ClojureScript"))

   :default
   (defn config-mappings [config]
     {#'*runner-name*       (:runner config)
      #'*runner*            (if (:runner config) (load-runner (:runner config)) (active-runner))
      #'*reporters*         (if (:reporters config) (map load-reporter (:reporters config)) (active-reporters))
      #'*specs*             (:specs config)
      #'*sources*           (:sources config)
      #'*color?*            (:color config)
      #'*profile?*          (:profile config)
      #'*omit-pending?*     (:omit-pending config)
      #'*full-stack-trace?* (some? (:stacktrace config))
      #'*tag-filter*        (parse-tags (:tags config))
      #'*line-targets*      (or (:line-targets config) {})})

   )

(defn with-config
  "Runs the given function with all the configurations set.  Useful in cljs because config-mappings can't be used."
  [config action]
  (binding [*runner-name*       (:runner config)
            *runner*            (if (:runner config) (load-runner (:runner config)) (active-runner))
            *reporter-names*    (:reporters config)
            *reporters*         (if (:reporters config) (mapv load-reporter (:reporters config)) (active-reporters))
            *specs*             (:specs config)
            *sources*           (:sources config)
            *color?*            (:color config)
            *profile?*          (:profile config)
            *omit-pending?*     (:omit-pending config)
            *full-stack-trace?* (some? (:stacktrace config))
            *tag-filter*        (parse-tags (:tags config))
            *line-targets*      (or (:line-targets config) {})]
    (action)))
