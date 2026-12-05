#include <windows.h>
#include <jni.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include "transcen_authority.h"
#include "sealed_authority.h"
int main(int argc,char **argv){
    size_t count=sizeof(transcen_authority)/sizeof(transcen_authority[0]);
    for(size_t i=0;i<count;i++){
        const transcen_authority_entry *image=&transcen_authority[i];unsigned char *out=malloc((size_t)image->size);
        if(!out||transcen_unseal_authority(image,out)<0){fprintf(stderr,"AUTHORITY_DECRYPT_FAILED index=%zu\n",i);return 1;}
        SecureZeroMemory(out,(size_t)image->size);free(out);
    }
    transcen_authority_entry changed=transcen_authority[0];unsigned char *cipher=malloc((size_t)changed.size),*out=malloc((size_t)changed.size);
    if(!cipher||!out)return 2;memcpy(cipher,changed.cipher,(size_t)changed.size);cipher[0]^=1;changed.cipher=cipher;
    if(transcen_unseal_authority(&changed,out)>=0){fprintf(stderr,"TAMPER_ACCEPTED\n");return 3;}
    for(int i=0;i<changed.size;i++)if(out[i]){fprintf(stderr,"FAILED_PLAINTEXT_NOT_ERASED\n");return 4;}
    changed=transcen_authority[0];changed.tag[0]^=1;
    if(transcen_unseal_authority(&changed,out)>=0)return 5;
    changed=transcen_authority[0];changed.name="forged/Class";
    if(transcen_unseal_authority(&changed,out)>=0)return 6;
    free(cipher);free(out);
    unsigned char *baseline=malloc((size_t)transcen_sealed_baseline.size);
    if(!baseline||transcen_unseal_authority(&transcen_sealed_baseline,baseline)<0)return 7;
    if(argc==2){FILE *file=fopen(argv[1],"wb");if(!file)return 8;if(fwrite(baseline,1,(size_t)transcen_sealed_baseline.size,file)!=(size_t)transcen_sealed_baseline.size)return 9;fclose(file);}
    SecureZeroMemory(baseline,(size_t)transcen_sealed_baseline.size);free(baseline);
    printf("AUTHENTICATED_CLASS_IMAGES=%zu TAMPER_CIPHERTEXT_TAG_NAME_REJECTED=3 FAILURE_BUFFER_ERASED=1 REPAIR_ZIP_AUTHENTICATED=1\n",count);return 0;
}
