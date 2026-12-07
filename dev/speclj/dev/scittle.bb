(ns speclj.dev.scittle
  "Runs specs inside Scittle in headless Chrome.

  Serves speclj's ClojureScript sources, Scittle and the spec files (at their
  paths in the project) on a free localhost port, builds a page that loads them
  after `load-order`, opens it in headless Chrome and collects what the page
  prints, which it sends back line by line (`console-relay`).  Exits 1 on any
  failure, on any Scittle error, or if the run never finishes.

  scittle.js is downloaded once from jsDelivr into ~/.cache/speclj/scittle/ and checked
  against `scittle-sha256`, so the run needs only Babashka and Chrome.

    bb spec-scittle                      # runs `default-specs`
    bb spec-scittle path/to/x_spec.cljc  # runs the given files instead
    CHROME=/path/to/chrome bb spec-scittle"
  (:require [babashka.fs :as fs]
            [babashka.http-client :as http-client]
            [clojure.string :as str]
            [org.httpkit.server :as http]
            [speclj.dev.chrome :as chrome]))

(def scittle-version "0.8.33")
(def scittle-sha256 "e04a33ff90947057772f42e683314e9c9f8671ebb922398208b4ad1c76991373")
(def scittle-url (str "https://cdn.jsdelivr.net/npm/scittle@" scittle-version "/dist/scittle.js"))
(def scittle-dir
  "Where scittle.js is kept between runs: $XDG_CACHE_HOME or ~/.cache, so a clean doesn't remove it."
  (str (or (System/getenv "XDG_CACHE_HOME") (str (System/getProperty "user.home") "/.cache"))
       "/speclj/scittle/" scittle-version "/"))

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


(def console-relay
  ;; Sends each console.log/console.error line, and uncaught errors, to the runner
  ;; at /log.  A synchronous request keeps the lines in order.
  "(function(){function s(t){try{var x=new XMLHttpRequest();x.open('POST','/log',false);x.send(t)}catch(_){}}function j(a){return Array.prototype.join.call(a,' ')}var l=console.log,e=console.error;console.log=function(){s(j(arguments));l.apply(console,arguments)};console.error=function(){s('ERROR: '+j(arguments));e.apply(console,arguments)};window.addEventListener('error',function(ev){s('UNCAUGHT: '+ev.message)});window.addEventListener('unhandledrejection',function(ev){s('UNCAUGHT: '+ev.reason)})})();")

(defn- scittle-tag [src]
  (str "<script type=\"application/x-scittle\" src=\"" src "\"></script>"))

(defn page [specs]
  (str/join "\n"
    (concat
      ["<!doctype html>"
       "<html><head><meta charset=\"utf-8\"><title>speclj in Scittle</title></head><body>"
       (str "<script>" console-relay "</script>")
       "<script src=\"/scittle/scittle.js\"></script>"]
      (map #(scittle-tag (str "/src/" %)) load-order)
      (map #(scittle-tag (str "/" %)) specs)
      ["<script type=\"application/x-scittle\">"
       "(speclj.run.standard/arm)"
       (str "(println (str \"" chrome/marker "\" (speclj.run.standard/run-specs :color true :reporters [\"documentation\"])))")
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

(defn handler
  "Serves the page, Scittle, speclj's sources and the specs.  Lines the page posts
   to /log go to log."
  ([specs] (handler specs (fn [_])))
  ([specs log]
   (fn [{:keys [uri request-method body]}]
     (cond
       (= "/" uri) (text-response "text/html" (page specs))
       (and (= :post request-method) (= "/log" uri)) (do (log (if body (slurp body) "")) {:status 204})
       (str/starts-with? uri "/scittle/") (file-response (when-not (str/includes? uri "..")
                                                           (str scittle-dir (subs uri 9))))
       (str/starts-with? uri "/src/") (file-response (source-file (subs uri 5)))
       (contains? (set specs) (subs uri 1)) (file-response (subs uri 1))
       :else {:status 404 :body "Not found"}))))

(defn- free-port []
  (with-open [s (java.net.ServerSocket. 0)] (.getLocalPort s)))

(defn- sha256 [file]
  (let [digest (java.security.MessageDigest/getInstance "SHA-256")]
    (apply str (map #(format "%02x" %) (.digest digest (fs/read-all-bytes file))))))

(defn ensure-scittle
  "Downloads scittle.js into scittle-dir unless it is there.  Returns nil, or why it failed."
  []
  (let [file (str scittle-dir "scittle.js")]
    (when-not (fs/exists? file)
      (try
        (let [{:keys [status body]} (http-client/get scittle-url {:as :bytes :throw false})
              tmp (str file ".download")]
          (if (not= 200 status)
            (str "downloading " scittle-url " gave HTTP " status)
            (do (fs/create-dirs scittle-dir)
                (fs/write-bytes tmp body)
                (if (= scittle-sha256 (sha256 tmp))
                  (do (fs/move tmp file {:replace-existing true}) nil)
                  (do (fs/delete tmp) (str scittle-url " does not match its expected SHA-256"))))))
        (catch Exception e (str "downloading " scittle-url " failed: " (ex-message e)))))))

(def timeout-ms 60000)

(defn- await-output
  "Waits until the page has printed the marker, or has reported an error and gone
   quiet for 3 seconds, or timeout-ms has passed.  Returns the output."
  [lines]
  (let [started (System/currentTimeMillis)]
    (loop [seen 0 quiet-since started]
      (let [out (str/join "\n" @lines)
            now (System/currentTimeMillis)
            n   (count @lines)]
        (cond
          (chrome/finished? out) out
          (> (- now started) timeout-ms) out
          (and (re-find #"(?m)^(UNCAUGHT|ERROR): " out) (= n seen) (> (- now quiet-since) 3000)) out
          :else (do (Thread/sleep 50) (recur n (if (= n seen) quiet-since now))))))))

(defn run
  "Runs the specs and returns the exit code."
  [specs]
  (if-let [problem (ensure-scittle)]
    (do (println (str "spec-scittle: " problem)) 1)
    (if-let [path (chrome/find-chrome)]
      (let [lines   (atom [])
            port    (free-port)
            stop    (http/run-server (handler specs #(swap! lines conj %)) {:ip "127.0.0.1" :port port})
            browser (chrome/start path (str "http://127.0.0.1:" port "/"))
            out     (try (await-output lines) (finally (stop)))
            err     (chrome/stop browser)]
        (chrome/report "spec-scittle" out err))
      (chrome/no-chrome "spec-scittle"))))

(defn -main [& args]
  (System/exit (run (or (seq args) default-specs))))
