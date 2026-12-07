(ns speclj.dev.chrome
  "Opens a spec page in headless Chrome and reads back what it printed.

  The page copies its console output into <pre id=\"out\"> (see `console-mirror`)
  and ends with a `marker` line giving the failure count.  Chrome's --dump-dom
  prints the page once it has loaded, so no browser driver is needed.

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

(defn dump-dom
  "Loads url in headless Chrome with a throwaway profile and returns {:exit :dom :err}."
  [chrome url]
  (let [profile (.toFile (Files/createTempDirectory "speclj-chrome-" (make-array FileAttribute 0)))
        err     (File/createTempFile "speclj-chrome-" ".err")]
    (try
      (let [command [chrome "--headless=new" "--disable-gpu" "--no-sandbox" "--no-first-run" "--mute-audio" "--allow-file-access-from-files"
                     (str "--user-data-dir=" profile) "--virtual-time-budget=30000" "--dump-dom" url]
            process (.start (doto (ProcessBuilder. ^java.util.List command) (.redirectError err)))
            _       (.close (.getOutputStream process))
            dom     (slurp (.getInputStream process))]
        {:exit (.waitFor process) :dom dom :err (slurp err)})
      (finally
        (delete-tree profile)
        (.delete err)))))

(defn page-output
  "The text of <pre id=\"out\"> in a dumped page, or nil."
  [dom]
  (when-let [[_ body] (re-find #"(?s)<pre id=\"out\">(.*?)</pre>" dom)]
    (-> body (str/replace "&lt;" "<") (str/replace "&gt;" ">") (str/replace "&quot;" "\"")
        (str/replace "&#39;" "'") (str/replace "&amp;" "&"))))

(defn run-page
  "Opens url, prints what the page printed, and returns the exit code: 0 when the
   page finished with no failures and no errors, otherwise 1."
  [label url]
  (if-let [chrome (find-chrome)]
    (let [{:keys [dom err]} (dump-dom chrome url)
          out          (or (page-output dom) "")
          [_ failures] (re-find (re-pattern (str marker "(\\d+)")) out)]
      (println (str/trim (str/replace out (re-pattern (str marker "\\d+")) "")))
      (cond
        (nil? failures)
        (do (println (str "\n" label ": the run did not finish. Chrome said:"))
            (println (str/trim err))
            1)

        (re-find #"(?m)^(UNCAUGHT|ERROR): " out)
        (do (println (str "\n" label ": the page reported an error.")) 1)

        (pos? (Long/parseLong failures)) 1
        :else 0))
    (do (println (str label ": no Chrome found; set CHROME=/path/to/chrome")) 1)))
