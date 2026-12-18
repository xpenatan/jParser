cmake_minimum_required(VERSION 3.20)
project(jparser_binder_consumer LANGUAGES CXX)

add_executable(binder-smoke "${GENERATED}/webidl/check.cpp")
target_compile_features(binder-smoke PRIVATE cxx_std_20)
target_compile_options(binder-smoke PRIVATE -fexceptions)
target_include_directories(binder-smoke PRIVATE "${GLUE}" "${SDK}/include")
unset(testlib CACHE)
find_library(testlib NAMES testlib PATHS "${SDK}/lib" NO_DEFAULT_PATH NO_CMAKE_FIND_ROOT_PATH REQUIRED)
target_link_libraries(binder-smoke PRIVATE "${testlib}")
target_link_options(binder-smoke PRIVATE --no-entry -fexceptions -sMODULARIZE=1 -sENVIRONMENT=node
    -sWASM_BIGINT=1 -sEXPORTED_RUNTIME_METHODS=UTF8ToString --post-js "${GLUE}/binder.js")
set_property(TARGET binder-smoke APPEND PROPERTY LINK_DEPENDS "${GLUE}/binder.js")
