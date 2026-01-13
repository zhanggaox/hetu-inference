#!/bin/bash
contName=inference
dockerId=`docker ps -a| grep $contName | awk '{print $1}'`
if [ "$dockerId" = "" ]
then
     echo "Container $contName not found"
     exit 0
fi
docker rm -f $contName
docker rmi $contName
echo "Container $contName stopped and removed"
