//package org.dromara.ai.grpc;
//
//import io.grpc.stub.StreamObserver;
//import lombok.RequiredArgsConstructor;
//import lombok.extern.slf4j.Slf4j;
//import net.devh.boot.grpc.server.service.GrpcService;
//import org.dromara.ai.pttest.PtTestCallbackServiceGrpc;
//import org.dromara.ai.service.IPtTestTaskService;
//import org.dromara.ai.pttest.PtTestCallbackProto.*;
//
///**
// * PT测试回调gRPC服务实现
// * <p>
// * �?Python 侧调用，用于回调任务进度和结果
// *
// * @author zhanggaoxue
// * @since 2026-04-13
// */
//@Slf4j
//@GrpcService
//@RequiredArgsConstructor
//public class PtTestCallbackServiceImpl extends PtTestCallbackServiceGrpc.PtTestCallbackServiceImplBase {
//
//    private final IPtTestTaskService ptTestTaskService;
//
//    @Override
//    public void onFileCompleted(FileCompletedRequest request,
//                                StreamObserver<FileCompletedResponse> responseObserver) {
//        try {
//            log.info("收到文件完成回调: taskId={}, filePath={}, status={}, detections={}",
//                request.getTaskId(), request.getFilePath(), request.getStatus(), request.getTotalDetections());
//
//            ptTestTaskService.onFileCompleted(
//                request.getTaskId(),
//                request.getFilePath(),
//                request.getStatus(),
//                request.getGpuId(),
//                request.getTotalDetections(),
//                request.getElapsedSeconds(),
//                request.getErrorMessage(),
//                request.getTotalFiles(),
//                request.getProcessedFiles(),
//                request.getDetectionJson()
//            );
//
//            FileCompletedResponse response = FileCompletedResponse.newBuilder()
//                .setSuccess(true)
//                .setMessage("OK")
//                .build();
//
//            responseObserver.onNext(response);
//            responseObserver.onCompleted();
//
//        } catch (Exception e) {
//            log.error("处理文件完成回调异常: taskId={}", request.getTaskId(), e);
//
//            FileCompletedResponse response = FileCompletedResponse.newBuilder()
//                .setSuccess(false)
//                .setMessage("Error: " + e.getMessage())
//                .build();
//
//            responseObserver.onNext(response);
//            responseObserver.onCompleted();
//        }
//    }
//
//    @Override
//    public void onTaskCompleted(TaskCompletedRequest request,
//                                StreamObserver<TaskCompletedResponse> responseObserver) {
//        try {
//            log.info("收到任务完成回调: taskId={}, totalFiles={}, successFiles={}, failedFiles={}",
//                request.getTaskId(), request.getTotalFiles(), request.getSuccessFiles(), request.getFailedFiles());
//
//            ptTestTaskService.onTaskCompleted(
//                request.getTaskId(),
//                request.getOutputDir(),
//                request.getSummaryJson(),
//                request.getElapsedSeconds(),
//                request.getTotalFiles(),
//                request.getSuccessFiles(),
//                request.getFailedFiles()
//            );
//
//            TaskCompletedResponse response = TaskCompletedResponse.newBuilder()
//                .setSuccess(true)
//                .setMessage("OK")
//                .build();
//
//            responseObserver.onNext(response);
//            responseObserver.onCompleted();
//
//        } catch (Exception e) {
//            log.error("处理任务完成回调异常: taskId={}", request.getTaskId(), e);
//
//            TaskCompletedResponse response = TaskCompletedResponse.newBuilder()
//                .setSuccess(false)
//                .setMessage("Error: " + e.getMessage())
//                .build();
//
//            responseObserver.onNext(response);
//            responseObserver.onCompleted();
//        }
//    }
//
//    @Override
//    public void onTaskFailed(TaskFailedRequest request,
//                             StreamObserver<TaskFailedResponse> responseObserver) {
//        try {
//            log.error("收到任务失败回调: taskId={}, error={}",
//                request.getTaskId(), request.getErrorMessage());
//
//            ptTestTaskService.onTaskFailed(
//                request.getTaskId(),
//                request.getErrorMessage(),
//                request.getErrorDetail()
//            );
//
//            TaskFailedResponse response = TaskFailedResponse.newBuilder()
//                .setSuccess(true)
//                .setMessage("OK")
//                .build();
//
//            responseObserver.onNext(response);
//            responseObserver.onCompleted();
//
//        } catch (Exception e) {
//            log.error("处理任务失败回调异常: taskId={}", request.getTaskId(), e);
//
//            TaskFailedResponse response = TaskFailedResponse.newBuilder()
//                .setSuccess(false)
//                .setMessage("Error: " + e.getMessage())
//                .build();
//
//            responseObserver.onNext(response);
//            responseObserver.onCompleted();
//        }
//    }
//}
