(ns speclj.dev.cljs
  (:require [cljs.build.api :as api]
            [clojure.java.io :as io]
            [speclj.dev.chrome :as chrome])
  (:import (cljs.closure Compilable Inputs)))

(def build-options
  {:development {:optimizations  :none
                 :output-to      "target/specs.js"
                 :output-dir     "target/cljs"
                 :sources        ["spec/cljs" "spec/cljc"]
                 :cache-analysis true
                 :source-map     true
                 :pretty-print   true
                 :verbose        true
                 :watch-fn       (fn [] (println "Success!"))
                 }
   :ci          {
                 :cache-analysis false
                 :optimizations  :advanced
                 :output-to      "target/specs.js"
                 :output-dir     "target/cljs"
                 :sources        ["spec/cljs" "spec/cljc"]
                 :pretty-print   false
                 :verbose        false
                 :watch-fn       (fn [] (println "Success!"))
                 }})

(defn ->build-key [build-key]
  (case build-key
    "ci" :ci
    :development))

(defn run-specs
  "Opens bin/specs.html in headless Chrome; ?run makes the page run the specs on load."
  []
  (let [page (.getAbsolutePath (io/file "bin/specs.html"))]
    (System/exit (chrome/run-page "cljs" (str "file://" page "?run")))))

(deftype Sources [build-options]
  Inputs
  (-paths [_] (map io/file (:sources build-options)))
  Compilable
  (-compile [_ opts] (mapcat #(cljs.closure/compile-dir (io/file %) opts) (:sources build-options)))
  (-find-sources [_ opts] (mapcat #(cljs.closure/-find-sources % opts) (:sources build-options))))

(defn -main [& args]
  (let [build-key (->build-key (first args))
        build     (get build-options build-key)]
    (api/build (Sources. build) build)
    (run-specs)))
