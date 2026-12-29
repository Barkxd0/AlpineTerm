#include <SDL2/SDL.h>
#include <stdio.h>
#include <math.h>
int main(void) {
    if(SDL_Init(SDL_INIT_VIDEO|SDL_INIT_AUDIO)) {puts(SDL_GetError());return 1;}
    SDL_Window *win=SDL_CreateWindow("Touch test",0,0,320,240,0);
    if(!win){puts(SDL_GetError());return 2;}
    SDL_Surface *s=SDL_GetWindowSurface(win);
    if(!s)return 3;
    SDL_AudioSpec spec={.freq=44100,.format=AUDIO_S16SYS,.channels=1,.samples=512};
    SDL_AudioDeviceID dev=SDL_OpenAudioDevice(NULL,0,&spec,NULL,0);
    if(!dev){fprintf(stderr,"Open audio: %s\n",SDL_GetError());return 5;}
    fprintf(stderr,"Audio: %s\n",SDL_GetCurrentAudioDriver());
    SDL_FillRect(s,NULL,SDL_MapRGB(s->format,200,10,10));
    SDL_UpdateWindowSurface(win);
    SDL_Event e;
    while(SDL_WaitEventTimeout(&e,15000)){
        if(e.type==SDL_MOUSEWHEEL)fprintf(stderr,"Wheel %d\n",e.wheel.y);
        if(e.type==SDL_MOUSEBUTTONDOWN){
            fprintf(stderr,"SDL received %d,%d button %d\n",e.button.x,e.button.y,e.button.button);
            SDL_FillRect(s,NULL,SDL_MapRGB(s->format,0,230,20));
            SDL_UpdateWindowSurface(win);
            short samples[8820];
            for(int i=0;i<8820;i++)samples[i]=2000*sin(i*0.079)*sin(i*3.14159/8820);
            SDL_QueueAudio(dev,samples,sizeof samples);
            SDL_PauseAudioDevice(dev,0);
            SDL_Delay(650);SDL_CloseAudioDevice(dev);SDL_Quit();return 0;
        }
    }
    return 4;
}
