package com.catnib.poc.tm.grpc;

import com.catnib.poc.tm.contracts.HelloRequest;
import com.catnib.poc.tm.contracts.HelloResponse;
import com.catnib.poc.tm.contracts.TmHelloServiceGrpc;
import io.grpc.stub.StreamObserver;
import org.springframework.stereotype.Component;

@Component
public class TmHelloServiceImpl extends TmHelloServiceGrpc.TmHelloServiceImplBase {

    @Override
    public void sayHello(HelloRequest request, StreamObserver<HelloResponse> responseObserver) {
        String message = "Hello from TM: " + request.getName();
        responseObserver.onNext(HelloResponse.newBuilder().setMessage(message).build());
        responseObserver.onCompleted();
    }
}
