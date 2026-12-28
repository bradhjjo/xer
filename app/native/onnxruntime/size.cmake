# Included by ONNX Runtime's own project() call (scripts/build-onnxruntime.sh). The code that reads and
# prepares a model is most of the library, and is built for size. What runs the model, onnxruntime_providers
# and onnxruntime_mlas, keeps -O3, so speech is as fast as with Microsoft's build.
function(xer_build_for_size)
  foreach(target onnx onnx_proto libprotobuf-lite onnxruntime_graph onnxruntime_session onnxruntime_optimizer
          onnxruntime_framework)
    target_compile_options(${target} PRIVATE -Oz)
  endforeach()
  target_link_options(onnxruntime PRIVATE -Wl,--icf=all -Wl,--pack-dyn-relocs=android)
endfunction()
cmake_language(DEFER CALL xer_build_for_size)
