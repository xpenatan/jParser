plugins { `java-library` }

dependencies {
    compileOnlyApi(project(":examples:SharedLib:libB:core"))
    compileOnlyApi(project(":examples:SharedLib:libC:core"))
    compileOnlyApi(project(":examples:SharedLib:libD:core"))
}
