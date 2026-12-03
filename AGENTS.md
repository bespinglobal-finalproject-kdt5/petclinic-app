# PetClinic 애플리케이션 작업 지침

## 한글로 설명한다

작업 설명, 커밋 제목·본문, PR, 리뷰 댓글, 새 코드 주석은 한글로 쓴다. 명령어, 파일 경로, GitHub 변수명, 오류 메시지는 원문을 유지한다. “운영 APP” 대신 상황에 맞게 **프런트엔드**, **웹 배포 GitHub Actions**, **EKS에서 실행되는 WAS**라고 쓴다.

## 수정할 곳과 배포 흐름을 확인한다

- **웹 화면**은 `petclinic-docker/frontend/`, **진료 API**는 `petclinic-docker/backend/`에서 시작한다. API 호출이나 응답을 바꾸면 그 값을 보내는 쪽과 읽는 쪽을 함께 확인한다. 운영에서 요청이 어느 Service로 전달되는지는 Kubernetes 저장소의 Gateway와 대조한다. [API 경로](https://github.com/bespinglobal-finalproject-kdt5/kubernetes/blob/main/networking/internal/gateway.yaml)
- **웹 배포**에서는 “어떤 버전을 배포하는가”와 “어디에 올리는가”를 구분한다. 자동 배포는 빌드가 GHCR에 게시한 이미지 주소를 `published_image`로 넘긴다. 배포 작업은 `s3-deploy` 환경의 `WEB_DEPLOY_TARGET`에서 계정·리전·S3 버킷·CloudFront ID를 읽는다. 이 흐름을 바꾸는 PR은 이미지 선택, 파일 업로드, 캐시 갱신 중 어느 단계에 영향을 주는지 보여 준다. [웹 빌드](.github/workflows/web-build-image.yml) · [웹 배포](.github/workflows/web-deploy-aws-s3.yml)
- **WAS 변경**은 WAS workflow가 임시 PostgreSQL로 검사하는 흐름을 확인한다. GHCR에 이미지를 게시한 결과와 EKS가 실제 실행하는 이미지 버전을 구분한다. 이미지 태그나 digest 전달 방식을 바꿀 때는 Kubernetes 저장소의 Deployment와 적용 단계를 확인한다. [WAS 빌드와 테스트](.github/workflows/was-build-image.yml) · [WAS Deployment](https://github.com/bespinglobal-finalproject-kdt5/kubernetes/blob/main/apps/was/deployment.yaml)
- 인프라 재구축으로 웹 배포 대상이 바뀌면 `petclinic-infra`의 출력 `web_deploy`와 GitHub 변수를 대조한다. 새 Secret, 스크립트나 수동 배포 단계를 제안할 때는 누가 언제 왜 실행할지 팀과 합의한다. 실제 자격 증명과 Secret 전체 값은 커밋·PR·실행 로그에 넣지 않는다.

## PR에 남길 내용

1. **왜** — 사용자가 겪는 문제나 배포가 잘못되는 상황을 예로 든다. 예를 들어 “한 빌드가 끝난 뒤 최신 태그를 다시 조회하면, 그사이 다른 빌드가 게시한 버전을 선택할 수 있다”라고 설명한다.
2. **무엇을** — 변경 파일·행을 링크하고 중요한 전·후 코드 또는 `diff`를 본문에 넣는다. 배포 대상을 넘기는 변수라면 쓰는 쪽과 읽는 쪽의 이름을 모두 적는다.
3. **어떤 영향이 있는지** — 사용자가 보는 화면·API가 달라지는지, 다음 빌드나 배포부터 달라지는지 적는다. 다른 팀의 작업이 필요하면 구현 여부와 필요한 입력을 명시한다.
4. **어떻게 확인했는지** — 실제 실행한 테스트와 결과를 적는다. 빌드 성공, GHCR 게시, 운영 S3 업로드, EKS 반영 중 어디까지 확인했는지 구분한다. 승인 대기나 건너뛴 작업은 그대로 표시한다. [팀 작업 절차](CONTRIBUTING.md)
