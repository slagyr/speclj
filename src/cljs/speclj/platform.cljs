(ns speclj.platform
  (:require [clojure.string :as str]))

(def endl "\n")
(def file-separator "/")
(def source-file-regex #".*\.clj(c|s)")

(defn re? [obj] (instance? js/RegExp obj))

;; Compiled ClojureScript takes these macros from platform.clj.  Scittle can't
;; load .clj files, so it uses these instead.  In Scittle there is no compiler,
;; so the code is always ClojureScript.
(defmacro if-cljs [then _else] then)

(defmacro try-catch-anything
  "Tries forms up until the last form, which is expected to be a `catch` form
  without a type; `:default` is used."
  [& forms]
  (let [body         (butlast forms)
        catch-form   (last forms)
        [catch-sym binding & catch-forms] (if (sequential? catch-form) catch-form [nil nil nil])
        catch-valid? (and (= 'catch catch-sym) (symbol? binding))]
    (if catch-valid?
      `(try ~@body (catch :default ~binding ~@catch-forms))
      `(throw (ex-info "Invalid catch form" {:catch '~catch-form})))))

;; nil rather than declare: in Scittle an unbound var is truthy.
(def ^:dynamic *bound-by-should-invoke* nil)

(defn bound-by-should-invoke? []
  *bound-by-should-invoke*)

(def throwable js/Object)
(def exception js/Error)

(defn difference-greater-than-delta? [expected actual delta]
  (> (abs (- expected actual)) (abs delta)))

(defn failure-source-str [e]
  (let [{ed-file :file ed-line :line} (ex-data e)]
    (cond
      ;; Loc captured at macroexpand time by speclj.core/-capture-loc.
      (and ed-file ed-line) (str ed-file ":" ed-line)
      (.-fileName e) (str (.-fileName e) ":" (or (.-lineNumber e) "?"))
      (.-stack e) (str/trim (nth (str/split-lines (.-stack e)) (count (str/split-lines (.-message e)))))
      :else "unkown-file:?")))

(defn error-message [e] (.-message e))
(defn error-str [e] (str e))
(defn stack-trace [e] (rest (str/split-lines (or (.-stack e) (.toString e)))))
(defn cause [e] (.-cause e))
(defn print-stack-trace [e] (println (or (.-stack e) "missing stack trace")))
(defn elide-level? [_stack-element] false)

(defn type-name [t] (if t (.-name t) "nil"))

(defn format-seconds [secs] (.toFixed secs 5))
(defn current-time [] (.getTime (js/Date.)))
(defn secs-since [start] (/ (- (.getTime (js/Date.)) start) 1000.0))

(set! *print-fn* (fn [thing] (.log js/console thing)))

;; Compiled ClojureScript only.  Scittle has no JavaScript globals for its
;; namespaces, so speclj.config resolves the var there instead.
(defn dynamically-invoke [ns-name fn-name]
  (let [code (str (str/replace ns-name "-" "_") "." (str/replace fn-name "-" "_") "();")]
    (js/eval code)))

(defn get-name [ns] (ns-name ns))
