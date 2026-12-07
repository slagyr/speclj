(ns speclj.dev.scittle
  "Runs specs inside Scittle in headless Chrome.

  Serves speclj's ClojureScript sources, Scittle (from node_modules) and the
  spec files (at their paths in the project) on a free localhost port, builds
  a page that loads them after `load-order`, opens it in headless Chrome and
  reads the results the page mirrors into <pre id=\"out\">.  Exits 1 on any
  failure, on any Scittle error, or if the run never finishes.

    bb spec-scittle                      # runs `default-specs`
    bb spec-scittle path/to/x_spec.cljc  # runs the given files instead
    CHROME=/path/to/chrome bb spec-scittle"
  (:require [babashka.fs :as fs]
            [babashka.process :as p]
            [clojure.string :as str]
            [org.httpkit.server :as http]))

(def load-order
  "speclj's files, in the order a Scittle page must load them.
   Keep in step with \"Running in Scittle\" in README.md."
  ["speclj/platform.cljs"
   "speclj/components.cljc"
   "speclj/results.cljc"
   "speclj/error.cljc"
   "speclj/stub.cljc"
   "speclj/config.cljc"
   "speclj/tags.cljc"
   "speclj/reporting.cljc"
   "speclj/line_filter.cljc"
   "speclj/running.cljc"
   "speclj/report/progress.cljc"
   "speclj/report/documentation.cljc"
   "speclj/report/silent.cljc"
   "speclj/run/standard.cljc"
   "speclj/core.cljc"])

(def default-specs
  "speclj's own specs that run unchanged in Scittle, then the Scittle-only ones.
   stub_spec is left out: it stubs clojure.core functions with should-invoke,
   and Scittle's clojure.core functions are not vars, so with-redefs can't
   replace them.  scittle_spec covers stubs instead."
  ["spec/cljc/speclj/spec_helper.cljc"
   "spec/cljc/speclj/config_spec.cljc"
   "spec/cljc/speclj/core_spec.cljc"
   "spec/cljc/speclj/line_filter_spec.cljc"
   "spec/cljc/speclj/platform_spec.cljc"
   "spec/cljc/speclj/report/documentation_spec.cljc"
   "spec/cljc/speclj/report/progress_spec.cljc"
   "spec/cljc/speclj/reporting_spec.cljc"
   "spec/cljc/speclj/should_spec.cljc"
   "spec/cljc/speclj/tags_spec.cljc"
   "spec/scittle/speclj/scittle_spec.cljs"])

(def source-dirs ["src/cljs/" "src/cljc/"])

(def marker "SPECLJ-SCITTLE failures=")

(def console-mirror
  ;; Copies console output into #out so the runner can read it from the DOM.
  "(function(){var o=document.getElementById('out');function w(p,a){o.textContent+=p+Array.prototype.join.call(a,' ')+'\\n'}var l=console.log,e=console.error;console.log=function(){w('',arguments);l.apply(console,arguments)};console.error=function(){w('ERROR: ',arguments);e.apply(console,arguments)};window.addEventListener('error',function(ev){w('UNCAUGHT: ',[ev.message])});window.addEventListener('unhandledrejection',function(ev){w('UNCAUGHT: ',[ev.reason])})})();")

(defn- scittle-tag [src]
  (str "<script type=\"application/x-scittle\" src=\"" src "\"></script>"))

(defn page [specs]
  (str/join "\n"
    (concat
      ["<!doctype html>"
       "<html><head><meta charset=\"utf-8\"><title>speclj in Scittle</title></head><body>"
       "<pre id=\"out\"></pre>"
       (str "<script>" console-mirror "</script>")
       "<script src=\"/scittle/scittle.js\"></script>"]
      (map #(scittle-tag (str "/src/" %)) load-order)
      (map #(scittle-tag (str "/" %)) specs)
      ["<script type=\"application/x-scittle\">"
       "(speclj.run.standard/arm)"
       (str "(println (str \"" marker "\" (speclj.run.standard/run-specs :color false :reporters [\"documentation\"])))")
       "</script>"
       "</body></html>"])))

(defn- text-response [content-type body]
  {:status 200 :headers {"Content-Type" content-type} :body body})

(defn- file-response [path]
  (if (and path (fs/regular-file? path))
    (text-response (if (str/ends-with? (str path) ".js") "text/javascript" "text/plain") (fs/file path))
    {:status 404 :body "Not found"}))

(defn- source-file
  "Finds a speclj file the way a classpath would: src/cljs or src/cljc."
  [path]
  (when-not (str/includes? path "..")
    (some #(let [f (str % path)] (when (fs/regular-file? f) f)) source-dirs)))

(defn handler [specs]
  (fn [{:keys [uri]}]
    (cond
      (= "/" uri) (text-response "text/html" (page specs))
      (str/starts-with? uri "/scittle/") (file-response (when-not (str/includes? uri "..")
                                                          (str "node_modules/scittle/dist/" (subs uri 9))))
      (str/starts-with? uri "/src/") (file-response (source-file (subs uri 5)))
      (contains? (set specs) (subs uri 1)) (file-response (subs uri 1))
      :else {:status 404 :body "Not found"})))

(defn- free-port []
  (with-open [s (java.net.ServerSocket. 0)] (.getLocalPort s)))

(defn- chrome []
  (or (System/getenv "CHROME")
      (first (filter fs/executable?
                     ["/Applications/Google Chrome.app/Contents/MacOS/Google Chrome"
                      "/Applications/Chromium.app/Contents/MacOS/Chromium"]))
      (some #(some-> (fs/which %) str) ["google-chrome" "google-chrome-stable" "chromium" "chromium-browser"])))

(defn- page-output [dom]
  (when-let [[_ body] (re-find #"(?s)<pre id=\"out\">(.*?)</pre>" dom)]
    (-> body (str/replace "&lt;" "<") (str/replace "&gt;" ">") (str/replace "&quot;" "\"")
        (str/replace "&#39;" "'") (str/replace "&amp;" "&"))))

(defn- dump-dom [chrome url]
  (let [profile (str (fs/create-temp-dir {:prefix "speclj-scittle-"}))]
    (try
      (p/shell {:out :string :err :string :continue true}
               chrome "--headless=new" "--disable-gpu" "--no-sandbox" "--no-first-run"
               "--mute-audio" (str "--user-data-dir=" profile)
               "--virtual-time-budget=30000" "--dump-dom" url)
      (finally (fs/delete-tree profile)))))

(defn run
  "Runs the specs and returns the exit code."
  [specs]
  (let [chrome (chrome)]
    (cond
      (nil? chrome)
      (do (println "spec-scittle: no Chrome found; set CHROME=/path/to/chrome") 1)

      (not (fs/exists? "node_modules/scittle/dist/scittle.js"))
      (do (println "spec-scittle: node_modules/scittle is missing; run `npm install`") 1)

      :else
      (let [port   (free-port)
            stop   (http/run-server (handler specs) {:ip "127.0.0.1" :port port})
            result (try (dump-dom chrome (str "http://127.0.0.1:" port "/"))
                        (finally (stop)))
            out    (or (page-output (:out result)) "")
            [_ failures] (re-find (re-pattern (str marker "(\\d+)")) out)]
        (println (str/trim (str/replace out (re-pattern (str marker "\\d+")) "")))
        (cond
          (nil? failures)
          (do (println "\nspec-scittle: the run did not finish. Chrome said:")
              (println (str/trim (:err result)))
              1)

          (re-find #"(?m)^(UNCAUGHT|ERROR): " out)
          (do (println "\nspec-scittle: Scittle reported an error.") 1)

          (pos? (parse-long failures)) 1
          :else 0)))))

(defn -main [& args]
  (System/exit (run (or (seq args) default-specs))))
