cmake_minimum_required(VERSION 3.16)
project(esp32_scale_host_tests LANGUAGES CXX)

set(CMAKE_CXX_STANDARD 17)
set(CMAKE_CXX_STANDARD_REQUIRED ON)
set(CMAKE_CXX_EXTENSIONS OFF)

add_compile_options(-Wall -Wextra -Werror)

enable_testing()

set(FW_ROOT "${CMAKE_CURRENT_SOURCE_DIR}/..")

add_library(scale_core STATIC
    "${FW_ROOT}/components/scale_sensor/src/scale_filter.cpp"
    "${FW_ROOT}/components/face_embedder/src/face_embedder.cpp"
    "${FW_ROOT}/components/net_mqtt/src/protocol_codec.cpp"
    "${FW_ROOT}/main/fsm.cpp"
)

target_include_directories(scale_core PUBLIC
    "${FW_ROOT}/components/scale_sensor/include"
    "${FW_ROOT}/components/face_embedder/include"
    "${FW_ROOT}/components/net_mqtt/include"
    "${FW_ROOT}/main"
)

add_executable(test_scale_filter test_scale_filter.cpp)
target_link_libraries(test_scale_filter PRIVATE scale_core)
add_test(NAME scale_filter COMMAND test_scale_filter)

add_executable(test_protocol_codec test_protocol_codec.cpp)
target_link_libraries(test_protocol_codec PRIVATE scale_core)
add_test(NAME protocol_codec COMMAND test_protocol_codec)

add_executable(test_fsm test_fsm.cpp)
target_link_libraries(test_fsm PRIVATE scale_core)
add_test(NAME fsm COMMAND test_fsm)
