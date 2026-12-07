(ns build
  (:require [cemerick.pomegranate.aether :as aether]
            [clojure.java.shell :as shell]
            [clojure.string :as str]
            [clojure.tools.build.api :as b]
            [codox.main :as codox]))

(def lib-name "speclj")
(def group-name "speclj")
(def basis (b/create-basis {:project "deps.edn"}))
(def src-dirs (:paths basis))
(def lib (symbol group-name lib-name))
(def version (str/trim (slurp "resources/speclj/VERSION")))
(def class-dir "target/classes")
(def jar-file (format "target/%s-%s.jar" lib-name version))
(def deploy-config {:coordinates       [lib version]
                    :jar-file          jar-file
                    :pom-file          (str/join "/" [class-dir "META-INF/maven" group-name lib-name "pom.xml"])
                    :repository        {"clojars" {:url      "https://clojars.org/repo"
                                                   :username (System/getenv "CLOJARS_USERNAME")
                                                   :password (System/getenv "CLOJARS_PASSWORD")}}
                    :transfer-listener :stdout})

(defn clean [_]
  (println "cleaning")
  (b/delete {:path "target"}))

(defn pom [_]
  (println "writing pom.xml")
  (b/write-pom {:basis     basis
                :class-dir class-dir
                :lib       lib
                :version   version
                ;; Clojars refuses a POM without a license.  Spelled out here rather than read
                ;; from an untracked ./pom.xml, which write-pom would otherwise pick up.
                :src-pom   :none
                :scm       {:url                 "https://github.com/slagyr/speclj"
                            :connection          "scm:git:git://github.com/slagyr/speclj.git"
                            :developerConnection "scm:git:ssh://git@github.com/slagyr/speclj.git"
                            :tag                 version}
                :pom-data  [[:description "speclj: Pronounced 'speckle', is a Behavior Driven Development framework for Clojure."]
                            [:url "https://github.com/slagyr/speclj"]
                            [:licenses
                             [:license
                              [:name "The MIT License"]
                              [:url "https://github.com/slagyr/speclj/blob/master/LICENSE"]
                              [:distribution "repo"]]]]}))

(defn javac [_]
  (println "compiling java")
  (b/javac {:src-dirs   ["src/clj" "src/cljc" "src/cljvm"]
            :class-dir  class-dir
            :basis      basis
            :javac-opts ["--release" "11"]}))

(defn jar [_]
  (clean nil)
  (javac nil)
  (pom nil)
  (println "building" jar-file)
  (b/copy-dir {:src-dirs   src-dirs
               :target-dir class-dir})
  (b/copy-file {:src "LICENSE" :target "target/classes/LICENSE"})
  (b/jar {:class-dir class-dir
          :jar-file  jar-file}))

(defn tag [_]
  (let [clean? (str/blank? (:out (shell/sh "git" "diff")))
        tags   (delay (->> (shell/sh "git" "tag") :out str/split-lines set))]
    (cond (not clean?) (do (println "ABORT: commit master before tagging") (System/exit 1))
          (contains? @tags version) (println "tag already exists")
          :else (do (println "pushing tag" version)
                    (shell/sh "git" "tag" version)
                    (shell/sh "git" "push" "--tags")))))

(defn install [_]
  (jar nil)
  (println "installing " (:coordinates deploy-config))
  (aether/install deploy-config))

(defn deploy [_]
  (tag nil)
  (jar nil)
  (println "deploying " (:coordinates deploy-config))
  (aether/deploy deploy-config))

(defn docs [_]
  (codox/generate-docs
    {:source-paths ["src/clj" "src/cljc" "src/cljvm"]
     :output-path  "doc"
     :source-uri   "https://github.com/slagyr/speclj/blob/master/{filepath}#L{line}"
     :name         "Speclj"
     :version      version
     :description  "(pronounced \"speckle\" [spek-uhl]) A TDD/BDD framework for Clojure"}))
