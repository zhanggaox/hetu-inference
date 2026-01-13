#!/bin/bash
workdir=$(cd $(dirname $0); pwd)
#workdir=`eval pwd`
imgName=inference
version=1.1.1
contName=inference
echo "baseDir: [$workdir]"
dockerId=`docker ps -a| grep $contName | awk '{print $1}'`

if [ ! "$dockerId" = "" ]
then
	echo "Container $contName already exists with ID: $dockerId"
	exit 0
fi

docker build -t $imgName .

docker run  --name $contName -dit -p 8880:8880 --restart=always \
-u root --privileged=true \
--gpus all \
-v /var/run/docker.sock:/var/run/docker.sock \
-v /usr/bin/docker:/usr/bin/docker \
-v $workdir/logs:/logs \
-v $workdir/config:/config \
-v /home/hetu/inference/service/hetu-inference:/home/hetu/inference/service/hetu-inference \
-v /home/hetu/inference/service/ai-service:/home/hetu/inference/service/ai-service \
$imgName:$version
docker logs -f $contName
