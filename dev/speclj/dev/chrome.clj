(ns speclj.dev.chrome
  "Opens a spec page in headless Chrome and reads back what it printed.

  A page ends with a `marker` line giving the failure count.  It reports in one of
  two ways, so no browser driver is needed:
  - bin/specs.html copies its console output into <pre id=\"out\"> (see
    `console-mirror`) and is read with --dump-dom, which prints the page after its
    load event (`run-page`).
  - The Scittle page sends each line back to the runner's own server, because
    Scittle loads its scripts after the load event (`start`, `stop`).
  Chrome runs on its real clock either way, so the reported run times are real.

  The ClojureScript runner (JVM) and the Scittle runner (Babashka) both use this,
  so it sticks to plain Java interop."
  (:require [clojure.java.io :as io]
            [clojure.string :as str])
  (:import (java.io File)
           (java.nio.file Files)
           (java.nio.file.attribute FileAttribute)))

(def marker "SPECLJ failures=")

(def console-mirror
  "JavaScript that copies console.log and console.error, and uncaught errors,
   into <pre id=\"out\">.  What is printed before that element exists (scripts in
   <head>) is held until it does.  bin/specs.html carries a copy of it."
  "(function(){var b='';function f(){var o=document.getElementById('out');if(o&&b){o.textContent+=b;b=''}}function w(p,a){b+=p+Array.prototype.join.call(a,' ')+'\\n';f()}document.addEventListener('DOMContentLoaded',f);var l=console.log,e=console.error;console.log=function(){w('',arguments);l.apply(console,arguments)};console.error=function(){w('ERROR: ',arguments);e.apply(console,arguments)};window.addEventListener('error',function(ev){w('UNCAUGHT: ',[ev.message])});window.addEventListener('unhandledrejection',function(ev){w('UNCAUGHT: ',[ev.reason])})})();")

(defn- executable? [path]
  (let [f (io/file path)] (and (.isFile f) (.canExecute f))))

(defn- on-path [name]
  (some #(let [f (io/file % name)] (when (executable? f) (str f)))
        (str/split (or (System/getenv "PATH") "") (re-pattern File/pathSeparator))))

(defn find-chrome
  "$CHROME, else Chrome or Chromium where macOS installs them, else on the PATH."
  []
  (or (System/getenv "CHROME")
      (first (filter executable? ["/Applications/Google Chrome.app/Contents/MacOS/Google Chrome"
                                  "/Applications/Chromium.app/Contents/MacOS/Chromium"]))
      (some on-path ["google-chrome" "google-chrome-stable" "chromium" "chromium-browser"])))

(defn- delete-tree [^File f]
  (when (.isDirectory f) (run! delete-tree (.listFiles f)))
  (.delete f))

(defn- temp-dir [] (.toFile (Files/createTempDirectory "speclj-chrome-" (make-array FileAttribute 0))))

(defn- command [chrome profile & args]
  (into [chrome "--headless=new" "--disable-gpu" "--no-sandbox" "--no-first-run" "--mute-audio"
         "--allow-file-access-from-files" (str "--user-data-dir=" profile)]
        args))

(defn dump-dom
  "Loads url in headless Chrome with a throwaway profile and returns {:exit :dom :err}.
   Chrome prints the page once its load event has run, so the page must finish its
   work by then: speclj's compiled specs do, run from the load handler."
  [chrome url]
  (let [profile (temp-dir)
        err     (File/createTempFile "speclj-chrome-" ".err")]
    (try
      (let [process (.start (doto (ProcessBuilder. ^java.util.List (command chrome profile "--dump-dom" url))
                              (.redirectError err)))
            _       (.close (.getOutputStream process))
            dom     (slurp (.getInputStream process))]
        {:exit (.waitFor process) :dom dom :err (slurp err)})
      (finally
        (delete-tree profile)
        (.delete err)))))

(defn start
  "Opens url in headless Chrome and leaves it running, for a page that reports back
   on its own (the Scittle runner's).  Pass the result to `stop`."
  [chrome url]
  (let [profile (temp-dir)
        err     (File/createTempFile "speclj-chrome-" ".err")
        process (.start (doto (ProcessBuilder. ^java.util.List (command chrome profile url))
                          (.redirectError err)
                          (.redirectOutput (java.lang.ProcessBuilder$Redirect/DISCARD))))]
    {:process process :profile profile :err err}))

(defn stop
  "Closes a Chrome opened by `start` and returns what it wrote to stderr."
  [{:keys [^Process process profile ^File err]}]
  (.destroy process)
  (when-not (.waitFor process 5 java.util.concurrent.TimeUnit/SECONDS) (.destroyForcibly process) (.waitFor process))
  (let [text (slurp err)]
    (delete-tree profile)
    (.delete err)
    text))

(defn page-output
  "The text of <pre id=\"out\"> in a dumped page, or nil."
  [dom]
  (when-let [[_ body] (re-find #"(?s)<pre id=\"out\">(.*?)</pre>" dom)]
    (-> body (str/replace "&lt;" "<") (str/replace "&gt;" ">") (str/replace "&quot;" "\"")
        (str/replace "&#39;" "'") (str/replace "&amp;" "&"))))

(defn finished? [out] (boolean (re-find (re-pattern (str marker "\\d+")) out)))

(defn report
  "Prints what a page printed and returns the exit code: 0 when it finished with no
   failures and no errors, otherwise 1.  err is Chrome's stderr, shown only when the
   page stopped without reporting an error."
  [label out err]
  (let [[_ failures] (re-find (re-pattern (str marker "(\\d+)")) out)]
    (println (str/trim (str/replace out (re-pattern (str marker "\\d+")) "")))
    (cond
      (re-find #"(?m)^(UNCAUGHT|ERROR): " out)
      (do (println (str "\n" label ": the page reported an error" (when-not failures " and did not finish") ".")) 1)

      (nil? failures)
      (do (println (str "\n" label ": the run did not finish. Chrome said:"))
          (println (str/trim err))
          1)

      (pos? (Long/parseLong failures)) 1
      :else 0)))

(defn no-chrome [label]
  (println (str label ": no Chrome found; set CHROME=/path/to/chrome"))
  1)

(defn run-page
  "Opens url with --dump-dom, prints what the page printed and returns the exit code."
  [label url]
  (if-let [chrome (find-chrome)]
    (let [{:keys [dom err]} (dump-dom chrome url)]
      (report label (or (page-output dom) "") err))
    (no-chrome label)))
